#include "mobile_finetuner/mobile_finetuner.h"
#include "finetune_ops/core/autograd_engine.h"
#include <fstream>
#include <cmath>
#include <algorithm>
#include <iostream>
#include <filesystem>
using namespace std;
using Model=ops::AutoModelForCausalLM;
static void ensure(bool x){if(!x)throw runtime_error("Qwen: formato o resultado invalido");}
static unique_ptr<Model> openModel(string dir,string checkpoint){
 auto m=Model::from_pretrained(dir);
 ops::AutoLoraConfig cfg;cfg.target_modules={"v_proj"};cfg.rank=2;cfg.alpha=4;cfg.dropout=0;cfg.seed=31;
 m->init_lora(cfg);
 ensure(!m->trainable_parameters().empty());
 if(!checkpoint.empty()){
  ifstream f(checkpoint,ios::binary);f.exceptions(ios::failbit|ios::badbit);
  for(auto p:m->trainable_parameters()){
   ensure(p->dtype()==ops::kFloat32);
   int64_t n;f.read((char*)&n,8);ensure(n==p->numel());
   f.read((char*)p->data<float>(),4*n);
   for(int i=0;i<n;i++)ensure(isfinite(p->data<float>()[i]));
  }
  ensure(f.rdbuf()->sgetc()==EOF);
 }
 return m;
}
static void save(Model& m,string path){
 ofstream f(path,ios::binary);f.exceptions(ios::failbit|ios::badbit);
 for(auto p:m.trainable_parameters()){
  ensure(p->dtype()==ops::kFloat32);
  int64_t n=p->numel();f.write((char*)&n,8);f.write((char*)p->data<float>(),4*n);
 }
 f.close();
}
// Qwen byte-level vocabulary: printable ASCII starts at ! (token 0).
// A compact task, step and variant code predicts a single tool digit.
static vector<int> input(int key,int variant){
 ensure(key>=0&&key<8);
 return {32+key/2,16+key%2,12,16+variant,25};
}
static ops::TensorPtr ids(vector<int> v){
 return make_shared<ops::Tensor>(vector<int64_t>{1,(int64_t)v.size()},v.data(),ops::kInt32,ops::kCPU);
}
static vector<float> predict(Model& m,int key){
 ops::autograd::GradModeGuard guard(false);
 auto logits=m.forward(ids(input(key,1)));
 ensure(logits->dtype()==ops::kFloat32&&logits->shape().back()>23);
 auto start=logits->data<float>()+logits->numel()-logits->shape().back()+16;
 vector<float> x(start,start+7);for(float f:x)ensure(isfinite(f));return x;
}
static int best(const vector<float>& x){return max_element(x.begin(),x.end())-x.begin();}
static vector<float> run(string dir,string old,string next,vector<int> samples,int key){
 auto m=openModel(dir,old);
 if(key>=0)return {(float)best(predict(*m,key))};
 ensure(samples.size()>0&&samples.size()<=8);
 vector<vector<float>> before;
 for(int i:samples){ensure(i>=0&&i%10<7);before.push_back(predict(*m,i/10));}
 {
  ops::AutoTrainerConfig cfg;cfg.learning_rate=0.0005f;
  ops::AutoTrainer trainer(*m,cfg);
  for(int i:samples){
   auto x=input(i/10,0);x.push_back(16+i%10);
   vector<int> labels(x.size(),-100);labels.back()=x.back();
   vector<float> mask(x.size(),1.f);
   auto a=make_shared<ops::Tensor>(vector<int64_t>{1,(int64_t)x.size()},mask.data(),ops::kFloat32,ops::kCPU);
   ensure(isfinite(trainer.train_step(ids(x),a,ids(labels)).loss));
  }
 }
 save(*m,next);
 auto reference=predict(*m,samples.front()/10);
 m.reset();
 auto loaded=openModel(dir,next);
 float a=0,b=0,ok=0,now=0,lost=0,delta=0;
 auto loss=[](vector<float> x,int target){float top=*max_element(x.begin(),x.end());double z=0;for(float f:x)z+=exp(f-top);return log(z)+top-x[target];};
 for(size_t j=0;j<samples.size();j++){
  int target=samples[j]%10;
  auto x=predict(*loaded,samples[j]/10);
  for(int k=0;k<7;k++){
   if(j==0)ensure(abs(reference[k]-x[k])<0.01f);
   delta=max(delta,abs(x[k]-before[j][k]));
  }
  a+=loss(before[j],target);b+=loss(x,target);
  bool prev=best(before[j])==target,cur=best(x)==target;
  ok+=prev;now+=cur;lost+=prev&&!cur;
 }
 return {a/samples.size(),b/samples.size(),ok,now,lost,delta};
}
#include "style.h"
#ifdef __ANDROID__
#include <jni.h>
extern "C" JNIEXPORT jfloatArray JNICALL Java_com_francorolhaiser_digi_phone_brain_QBridge_run(JNIEnv* e,jobject,jstring d,jstring o,jstring n,jintArray arr,jint key){
 try{
  auto str=[&](jstring s){auto p=e->GetStringUTFChars(s,nullptr);string r(p);e->ReleaseStringUTFChars(s,p);return r;};
  vector<int> v(e->GetArrayLength(arr));if(v.size())e->GetIntArrayRegion(arr,0,v.size(),v.data());
  auto values=key==-2?style(str(d),str(o),str(n),v):run(str(d),str(o),str(n),v,key);
  auto out=e->NewFloatArray(values.size());e->SetFloatArrayRegion(out,0,values.size(),values.data());return out;
 }catch(const exception& ex){e->ThrowNew(e->FindClass("java/lang/IllegalStateException"),ex.what());return nullptr;}
}
#else
int main(int argc,char** argv){
 if(argc==3){
  ifstream stream(argv[2]);int token;vector<int> values;
  while(stream>>token)values.push_back(token);
  auto rows=parse(values);ensure(rows.size()==3);
  auto metrics=style(argv[1],"","spanish.adapter",values);
  auto &r=rows.front();
  values.resize(3+r.prompt.size()+r.chosen.size()+r.rejected.size());
  auto z=style(argv[1],"spanish.adapter","",values);
  cout<<"Spanish style reload: "<<metrics[0]<<" -> "<<metrics[1]<<" margin "<<metrics[2]<<" -> "<<metrics[3]<<" gains "<<z[0]<<" / "<<z[1]<<endl;
  ensure(abs(z[0]-z[1])>1e-6f);return 0;
 }
 vector<int> test={3,151644,872,198,2,42,151645,2,56,151645};
 vector<int> data=test;
 data.insert(data.end(),{3,151644,872,199,2,42,151645,2,56,151645});
 auto v=style(argv[1],"","style.adapter",data);
 auto z=style(argv[1],"style.adapter","",test);
 ensure(abs(z[0]-z[1])>1e-6f);
 cout<<"Style reload: "<<v[0]<<" -> "<<v[1]<<" gains "<<z[0]<<" / "<<z[1]<<endl;
 auto r=run(argv[1],"","test.adapter",{0,11},-1);
 ensure(r[5]>0);
 cout<<"Qwen3 LoRA reload: loss "<<r[0]<<" -> "<<r[1]<<" logit delta "<<r[5]<<endl;
}
#endif
