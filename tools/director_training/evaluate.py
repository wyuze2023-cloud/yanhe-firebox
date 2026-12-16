"""Greedy held-out evaluation. Never counts teacher-forced predictions as exact matches."""
import argparse,json
from corpus import WORK
from train import rows,encode,load,PeftModel,torch

from protocol import score
@torch.inference_mode()
def evaluate(model,tok,examples,out,batch,scorer=score):
    model.eval()
    totals={}
    end=tok.convert_tokens_to_ids("<|im_end|>")
    with out.open("x",encoding="utf8") as f:
        for i in range(0,len(examples),batch):
            group=examples[i:i+batch]
            ps=[encode(tok,row)[0] for row in group]
            width=max(map(len,ps))
            ids=torch.tensor([[0]*(width-len(p))+p for p in ps],device="cuda")
            mask=torch.tensor([[0]*(width-len(p))+[1]*len(p) for p in ps],device="cuda")
            y=model.generate(input_ids=ids,attention_mask=mask,max_new_tokens=64,
                use_cache=True,do_sample=False,pad_token_id=end,eos_token_id=end)
            for row,seq in zip(group,y[:,width:].tolist()):
                raw=tok.decode(seq[:seq.index(end)] if end in seq else seq)
                result,simple=scorer(raw,row)
                for k,v in result.items(): totals[k]=totals.get(k,0)+int(v)
                f.write(json.dumps(dict(**row,raw=raw,score=result,program=simple),ensure_ascii=False)+"\n")
            f.flush()
            print(i+len(group),totals,flush=True)

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("--adapter")
    p.add_argument("--batch",type=int,default=4)
    p.add_argument("--split",choices=["test","dev","legacy","oral2"],default="test")
    args=p.parse_args()
    tok,model=load()
    path=WORK
    if args.adapter:
        path=WORK/args.adapter
        model=PeftModel.from_pretrained(model,path)
    if args.split=="oral2":
        examples=rows("test",WORK/"corpus-v2")
    elif args.split=="legacy":
        examples=[]
        for line in (WORK/"12.tsv").read_text(encoding="utf8").splitlines():
            text,n,t,a,b,_=line.split("\t")
            examples.append(dict(text=text,target="|".join([n,t,a,b])))
    else:
        # Only the test split has explicitly requested first and last cues on all rows.
        examples=rows(args.split)
        if args.split=="dev":
            examples=[x for i,x in enumerate(examples) if (i//12+i)%10 in (0,1,2,3,4,9)]
    evaluate(model,tok,examples,path/(args.split+"-scores.jsonl"),args.batch)
