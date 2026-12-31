"""Build the neutral rank-4 starting point for Digi's Gemma trainer. No base weights."""
from pathlib import Path
import hashlib
import torch
from gemma_lab import Gemma4TextConfig, Gemma4ForCausalLM, Delta, initialize
from safetensors.torch import save_file

# Text projection dimensions from google/gemma-4-E2B-it/config.json.
config = Gemma4TextConfig(
    hidden_size=1536, num_hidden_layers=35, num_attention_heads=8,
    head_dim=256, global_head_dim=512, num_key_value_heads=1,
    num_kv_shared_layers=20, hidden_size_per_layer_input=256,
    layer_types=(["sliding_attention"]*4 + ["full_attention"])*7,
)
with torch.device("meta"):
    model = Gemma4ForCausalLM(config)

torch.manual_seed(17)
adapters = {}
for path, module in model.named_modules():
    if path.endswith((".q_proj", ".v_proj")) and ".self_attn." in path:
        proxy = torch.nn.Linear(module.in_features, module.out_features, bias=False)
        adapters[path] = Delta(proxy)
assert sum(k.endswith(".q_proj") for k in adapters)==35
state = {k+"."+n:getattr(d,n).detach() for k,d in adapters.items() for n in ("a","b")}
file = Path("Gemma4-E2B-Digi-r4.safetensors")
save_file(state, str(file))
initialize(adapters, file)
assert all(torch.count_nonzero(d.a) and not torch.count_nonzero(d.b) for d in adapters.values())
print("Digi adapter", len(adapters), file.stat().st_size, hashlib.sha256(file.read_bytes()).hexdigest())
