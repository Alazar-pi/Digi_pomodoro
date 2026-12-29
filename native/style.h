// Each row contains a prompt, chosen completion and optional rejected completion.
// Only completion tokens participate in the shifted loss.
struct Example {vector<int> prompt,chosen,rejected;};
static vector<Example> parse(const vector<int>& raw){
 size_t pos=0;
 auto take=[&](int minimum){
  ensure(pos<raw.size());int n=raw[pos++];ensure(n>=minimum&&n<=64&&pos+n<=raw.size());
  vector<int> v(raw.begin()+pos,raw.begin()+pos+n);pos+=n;
  for(int t:v)ensure(t>=0&&t<151936);
  return v;
 };
 vector<Example> rows;
 while(pos<raw.size()){ensure(rows.size()<5);rows.push_back({take(1),take(1),take(0)});}
 return rows;
}
static ops::TensorPtr nll(Model& m,const Example& row,const vector<int>& answer){
 auto x=row.prompt;vector<int> labels(x.size(),-100);
 x.insert(x.end(),answer.begin(),answer.end());labels.insert(labels.end(),answer.begin(),answer.end());
 auto loss=ops::lm_cross_entropy(m.forward(ids(x)),ids(labels),-100,"mean");
 ensure(isfinite(loss->data<float>()[0]));return loss;
}
static vector<float> measure(Model& m,const Example& row){
 ops::autograd::GradModeGuard guard(false);
 float a=nll(m,row,row.chosen)->data<float>()[0];
 float b=row.rejected.empty()?a:nll(m,row,row.rejected)->data<float>()[0];
 return {a,b};
}
static void learn(Model& m,const vector<Example>& rows){
 auto params=m.trainable_parameters();
 vector<vector<float>> acc;
 for(auto p:params)acc.emplace_back(p->numel(),0.f);
 ops::AdamConfig cfg;cfg.learning_rate=.0002f;
 ops::Adam opt(cfg);
 auto add=[&](const Example& row,const vector<int>& completion,float factor){
  opt.zero_grad(params);
  auto loss=nll(m,row,completion);
  loss->backward();
  for(size_t i=0;i<params.size();i++){
   auto g=params[i]->grad();ensure(g&&g->dtype()==ops::kFloat32&&g->shape()==params[i]->shape());
   for(int64_t k=0;k<g->numel();k++)acc[i][k]+=factor*g->data<float>()[k];
  }
 };
 // One batch step from the frozen previous policy. At this point the
 // DPO log-ratio difference is exactly zero, so sigmoid(-beta*0)=1/2.
 // Convert mean CE to summed token NLL for DPO, retain mean CE for SFT.
 for(size_t i=1;i<rows.size();i++){
  const auto& r=rows[i];constexpr float halfBeta=.05f;
  add(r,r.chosen,1.f+(r.rejected.empty()?0.f:halfBeta*r.chosen.size()));
  if(!r.rejected.empty())add(r,r.rejected,-halfBeta*r.rejected.size());
 }
 vector<ops::TensorPtr> grads;
 for(size_t i=0;i<params.size();i++){
  auto g=params[i]->grad();grads.push_back(g);
  for(int64_t k=0;k<g->numel();k++){
   float f=acc[i][k]/(rows.size()-1);ensure(isfinite(f));g->data<float>()[k]=f;
  }
 }
 opt.clip_grad_norm(params,1.f);opt.step(params,grads);opt.zero_grad(params);
}
static vector<float> style(string dir,string old,string next,const vector<int>& data){
 auto rows=parse(data);ensure(!rows.empty());
 auto m=openModel(dir,old);auto& test=rows.front();
 auto pre=measure(*m,test);
 if(next.empty()){
  ensure(!old.empty()&&!test.rejected.empty()&&rows.size()==1);
  // Relative gain per token vs. unadapted Qwen, without a second resident model.
  for(auto p:m->trainable_parameters())fill_n(p->data<float>(),p->numel(),0.f);
  auto base=measure(*m,test);
  return {base[0]-pre[0],base[1]-pre[1]};
 }
 ensure(rows.size()>=2);
 try{learn(*m,rows);}catch(...){ops::autograd::Engine::instance().clear_graph();throw;}
 save(*m,next);auto ref=measure(*m,test);m.reset();m=openModel(dir,next);
 auto post=measure(*m,test);
 for(int i=0;i<2;i++)ensure(abs(ref[i]-post[i])<.001f);
 return {pre[0],post[0],pre[1]-pre[0],post[1]-post[0]};
}
