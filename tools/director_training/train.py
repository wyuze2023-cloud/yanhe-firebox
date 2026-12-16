"""Local Qwen3.5-2B QLoRA. Only the answer tokens contribute to loss."""
import argparse, hashlib, json, math, os, time
from pathlib import Path
from corpus import DATA, WORK, SYSTEM

os.environ["HF_HUB_OFFLINE"]="1"
os.environ["TOKENIZERS_PARALLELISM"]="false"
import torch
from safetensors import safe_open
from safetensors.torch import save_file
from transformers import AutoTokenizer, BitsAndBytesConfig, Qwen3_5ForCausalLM, Qwen3_5TextConfig
from peft import LoraConfig, get_peft_model, PeftModel

BASE=WORK/"base"
SHA="aa33250c4fc64891ddfaba3a314fd9542ea371843c387178b425fbcc5ed680b1"

def prepare():
    src=BASE/"model.safetensors-00001-of-00001.safetensors"
    with src.open("rb") as stream:
        assert hashlib.file_digest(stream,"sha256").hexdigest()==SHA
    dest=WORK/"text-only"
    dest.mkdir(exist_ok=True)
    config=json.loads((BASE/"config.json").read_text())["text_config"]
    cfg=Qwen3_5TextConfig(**config)
    cfg.architectures=["Qwen3_5ForCausalLM"]
    cfg.save_pretrained(dest)
    prefix="model.language_model."
    assert cfg.tie_word_embeddings
    with safe_open(src,framework="pt",device="cpu") as f:
        weights={"model."+k[len(prefix):]:f.get_tensor(k) for k in f.keys() if k.startswith(prefix)}
        assert len(weights)>200
        save_file(weights,dest/"model.safetensors",metadata={"format":"pt"})
    print("text-only checkpoint",len(weights),SHA)

def rows(name, directory=DATA):
    return [json.loads(line) for line in (directory/(name+".jsonl")).read_text(encoding="utf8").splitlines()]

def encode(tok,row):
    prompt=f"<|im_start|>system\n{SYSTEM}<|im_end|>\n<|im_start|>user\n{row['text']}<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"
    return tok.encode(prompt,add_special_tokens=False),tok.encode(row["target"]+"<|im_end|>",add_special_tokens=False)

def load():
    assert torch.cuda.is_available()
    print(torch.__version__,torch.cuda.get_device_name(),torch.cuda.mem_get_info())
    tok=AutoTokenizer.from_pretrained(BASE)
    q=BitsAndBytesConfig(load_in_4bit=True,bnb_4bit_compute_dtype=torch.bfloat16,
        bnb_4bit_quant_type="nf4",bnb_4bit_use_double_quant=True)
    model,info=Qwen3_5ForCausalLM.from_pretrained(WORK/"text-only",quantization_config=q,
        dtype=torch.bfloat16,device_map={"":0},output_loading_info=True)
    for key in ("missing_keys","unexpected_keys","mismatched_keys","error_msgs"):
        if info.get(key):raise RuntimeError(str(info[key])[:800])
    model.config.use_cache=False
    model.requires_grad_(False)
    return tok,model

def loss(model,batch):
    # Right padding is after all supervised positions. No pad tokens predict an answer.
    width=max(len(p)+len(a) for p,a in batch)
    ids=[]; labels=[]
    for p,a in batch:
        pad=width-len(p)-len(a)
        ids.append(p+a+[0]*pad)
        labels.append([-100]*(len(p)-1)+a+[-100]*(pad+1))
    x=torch.tensor(ids,device="cuda")
    y=torch.tensor(labels,device="cuda")
    core=model.get_base_model()
    h=core.model(input_ids=x,use_cache=False).last_hidden_state
    mask=y!=-100
    logits=core.lm_head(h[mask])
    return torch.nn.functional.cross_entropy(logits.float(),y[mask])

def train(args):
    torch.manual_seed(42)
    tok,base=load()
    config=LoraConfig(r=8,lora_alpha=16,lora_dropout=0.0,bias="none",task_type="CAUSAL_LM",
        target_modules=["q_proj","k_proj","v_proj","o_proj","down_proj","up_proj","out_proj"],
        layers_to_transform=list(range(12,24)),layers_pattern="layers")
    model=(PeftModel.from_pretrained(base,WORK/args.init,is_trainable=True)
           if args.init else get_peft_model(base,config))
    directory=WORK/args.corpus
    model.print_trainable_parameters()
    trainset=[encode(tok,x) for x in rows("train",directory)]
    dev=[encode(tok,x) for x in rows("dev",directory)[:12]]
    params=[p for p in model.parameters() if p.requires_grad]
    opt=torch.optim.AdamW(params,lr=args.lr,weight_decay=.01)
    total=min(args.steps,len(trainset)//args.batch)
    out=WORK/args.run
    out.mkdir(exist_ok=False)
    (out/"args.json").write_text(json.dumps(vars(args)))
    @torch.no_grad()
    def validate(step):
        model.eval()
        vals=[loss(model,dev[i:i+args.batch]).item() for i in range(0,len(dev),args.batch)]
        print("step",step,"dev_nll",sum(vals)/len(vals),flush=True)
        model.train()
    validate(0)
    start=time.monotonic()
    for i in range(total):
        lr=args.lr*min(1,(i+1)/10)*(.55+.45*math.cos(math.pi*i/total))
        opt.param_groups[0]["lr"]=lr
        opt.zero_grad(set_to_none=True)
        cost=loss(model,trainset[i*args.batch:(i+1)*args.batch])
        cost.backward()
        norm=torch.nn.utils.clip_grad_norm_(params,1.0,error_if_nonfinite=True)
        opt.step()
        step=i+1
        if step<=3 or step%10==0:
            print(step,"loss",round(cost.item(),4),"grad",round(norm.item(),4),"peak_MiB",torch.cuda.max_memory_allocated()//1048576,"elapsed",round(time.monotonic()-start,2),flush=True)
        if step in (1,25,total) or step%100==0:
            model.save_pretrained(out/f"step-{step}",save_embedding_layers=False)
            if step>1:validate(step)
    print("COMPLETE",total*args.batch,flush=True)

if __name__=="__main__":
    ap=argparse.ArgumentParser()
    ap.add_argument("--prepare",action="store_true")
    ap.add_argument("--batch",type=int,default=4)
    ap.add_argument("--steps",type=int,default=500)
    ap.add_argument("--lr",type=float,default=2e-4)
    ap.add_argument("--run",default="qlora-v1")
    ap.add_argument("--init")
    ap.add_argument("--corpus",default="corpus-v1")
    args=ap.parse_args()
    if args.prepare:prepare()
    train(args)
