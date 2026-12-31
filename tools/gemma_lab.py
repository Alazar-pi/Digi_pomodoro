"""Local Lab 7. Never loads private examples or pretrained weights in CI."""
import argparse
import json
import math
from pathlib import Path
import time
import resource
import torch
from torch import nn
from safetensors.torch import save_file, load_file
from transformers import AutoTokenizer, Gemma4ForCausalLM, Gemma4TextConfig


class Delta(nn.Module):
    def __init__(self, base, rank=4):
        super().__init__()
        self.base = base
        self.a = nn.Parameter(torch.empty(rank, base.in_features, device=base.weight.device))
        nn.init.kaiming_uniform_(self.a, a=math.sqrt(5))
        self.b = nn.Parameter(torch.zeros(base.out_features, rank, device=base.weight.device))

    def forward(self, x):
        y = self.base(x)
        return y + ((x.float() @ self.a.T) @ self.b.T).to(y.dtype)


def layer(model, path):
    parent, name = path.rsplit(".", 1)
    return model.get_submodule(parent), name


def attach(model, paths):
    model.requires_grad_(False)
    adapters = {}
    for path in paths:
        parent, name = layer(model, path)
        delta = Delta(getattr(parent, name))
        setattr(parent, name, delta)
        adapters[path] = delta
    return adapters


@torch.no_grad()
def merge(model, adapters):
    for path, d in adapters.items():
        parent, name = layer(model, path)
        d.base.weight.add_((d.b @ d.a).to(d.base.weight.dtype))
        setattr(parent, name, d.base)


def load_cycle(model, paths, filename, final):
    state = load_file(str(filename))
    adapters = attach(model, paths)
    with torch.no_grad():
        for path, d in adapters.items():
            for k in ("a", "b"):
                getattr(d, k).copy_(state[path+"."+k])
    if not final:
        merge(model, adapters)


def setup(args, device):
    if args.smoke:
        config = Gemma4TextConfig(
            vocab_size=96, vocab_size_per_layer_input=96, hidden_size=32,
            hidden_size_per_layer_input=8, intermediate_size=64, num_hidden_layers=2,
            num_attention_heads=2, num_key_value_heads=1, head_dim=16,
            global_head_dim=16, num_kv_shared_layers=0, num_global_key_value_heads=1,
            layer_types=["sliding_attention", "full_attention"])
        def create():
            torch.manual_seed(42)
            return Gemma4ForCausalLM(config).to(device)
        def pair(i):
            return ([[2, i, 11, 15, 30, 5]], [[-100, -100, -100, 15, 30, 5]])
        return create, [pair(i) for i in range(4, 10)], [pair(12)], [pair(16)]
    if not args.model or not args.examples:
        raise ValueError("Se requiere una carpeta local Gemma 4 y preferencias privadas.")
    tokenizer = AutoTokenizer.from_pretrained(args.model, local_files_only=True)
    def create():
        dtype = torch.bfloat16 if device == "cuda" and torch.cuda.is_bf16_supported() else torch.float32
        return Gemma4ForCausalLM.from_pretrained(args.model, dtype=dtype, local_files_only=True).to(device)

    def encode(q, a):
        prompt = [{"role":"user", "content":q}]
        def ids(messages, generate):
            rendered = tokenizer.apply_chat_template(messages, tokenize=False, add_generation_prompt=generate)
            return tokenizer.encode(rendered, add_special_tokens=False)
        prefix = ids(prompt, True)
        full = ids(prompt + [{"role":"assistant", "content":a}], False)
        if full[:len(prefix)] != prefix or len(full) <= len(prefix) or len(full) > 512:
            raise ValueError("Plantilla incompatible o ejemplo de más de 512 tokens.")
        return [full], [[-100]*len(prefix)+full[len(prefix):]]
    rows = json.loads(Path(args.examples).read_text())
    examples = {x["q"]: x["a"] for x in rows if x["q"].strip() and x["a"].strip()}
    if len(examples) < 6:
        raise ValueError("Guarda al menos seis preguntas diferentes.")
    controls = [("¿Cuánto es dos más dos?", "Cuatro."), ("¿Cuál es la capital de Perú?", "Lima.")]
    for q, _ in controls:
        examples.pop(q, None)
    if len(examples)<6:
        raise ValueError("Se necesitan seis ejemplos distintos de los controles.")
    pairs = [encode(q,a) for q,a in examples.items()]
    split = len(pairs)-max(1,len(pairs)//5)
    return create, pairs[:split], pairs[split:], [encode(q,a) for q,a in controls]


@torch.no_grad()
def initialize(adapters, path):
    state = load_file(str(path))
    if set(state) != {k+"."+n for k in adapters for n in ("a","b")}:
        raise ValueError("Las capas del adaptador no coinciden con el modelo.")
    for k,d in adapters.items():
        for n in ("a","b"):
            value = state[k+"."+n]
            target = getattr(d,n)
            if value.shape != target.shape or not torch.isfinite(value).all():
                raise ValueError("Factor incompatible")
            target.copy_(value)


def experiment(args, mode):
    out = Path(args.out)/mode
    out.mkdir(parents=True, exist_ok=False)
    device = "cuda" if torch.cuda.is_available() and not args.smoke else "cpu"
    create, train, holdout, controls = setup(args, device)
    model = create()
    torch.manual_seed(17)
    paths = [k for k,m in model.named_modules() if isinstance(m,nn.Linear)
             and k.endswith((".q_proj",".v_proj")) and ".self_attn." in k]
    assert paths
    def loss(x):
        ids, labels = (torch.tensor(v,device=device) for v in x)
        return model(input_ids=ids, labels=labels, use_cache=False).loss
    @torch.no_grad()
    def evaluate():
        model.eval()
        return {k:sum(float(loss(x)) for x in group)/len(group)
                for k,group in (("train",train),("held_out",holdout),("control",controls))}
    start=time.monotonic()
    report={"mode":mode, "synthetic":args.smoke, "baseline":evaluate(),"cycles":[]}
    for cycle in range(2):
        if cycle==0 or mode=="merge-reset":
            adapters=attach(model,paths)
            if cycle==0 and args.initial:
                initialize(adapters,args.initial)
            opt=torch.optim.AdamW([p for p in model.parameters() if p.requires_grad],
                                  lr=0.01 if args.smoke else 2e-4)
        model.train()
        for x in train:
            opt.zero_grad(set_to_none=True)
            value=loss(x)
            if not torch.isfinite(value):
                raise ArithmeticError("Pérdida no finita")
            value.backward()
            nn.utils.clip_grad_norm_([p for p in model.parameters() if p.requires_grad], 1.0)
            opt.step()
        state={k+"."+n:getattr(d,n).detach().cpu() for k,d in adapters.items() for n in ("a","b")}
        assert any(t.abs().max()>0 for k,t in state.items() if k.endswith(".b"))
        save_file(state, str(out/f"{cycle}.safetensors"))
        report["cycles"].append(evaluate())
        if cycle==0 and mode=="merge-reset":
            merge(model,adapters)
    del model, adapters, opt, value
    model=create()
    for i in ([0,1] if mode=="merge-reset" else [1]):
        load_cycle(model,paths,out/f"{i}.safetensors",i==1)
    report["reloaded"]=evaluate()
    for k,v in report["reloaded"].items():
        assert math.isclose(v,report["cycles"][-1][k],rel_tol=1e-4,abs_tol=1e-5)
    report.update(seconds=time.monotonic()-start,peak_rss=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss)
    (out/"report.json").write_text(json.dumps(report,indent=2,allow_nan=False))
    print(json.dumps(report))


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--smoke",action="store_true")
    parser.add_argument("--model")
    parser.add_argument("--examples")
    parser.add_argument("--initial",help="Adaptador inicial local de Digi para Gemma 4 E2B")
    parser.add_argument("--out",required=True)
    args=parser.parse_args()
    if args.smoke:
        torch.set_num_threads(1)
    for variant in ("lora","merge-reset"):
        experiment(args,variant)

