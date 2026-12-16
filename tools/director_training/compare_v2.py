"""Run the frozen oral set on both adapters, then replay old questions on R2."""
import gc
import json
from corpus import WORK, DATA
from corpus_v2 import OUT
from evaluate import evaluate
from train import load, PeftModel, torch, rows

def run():
    tok,base=load()
    model=PeftModel.from_pretrained(base,WORK/"qlora-v1/step-500",adapter_name="r1")
    model.load_adapter(WORK/"qlora-v2/step-400",adapter_name="r2")
    legacy=[]
    for line in (WORK/"12.tsv").read_text(encoding="utf8").splitlines():
        text,n,t,a,b,_=line.split("\t")
        legacy.append(dict(text=text,target="|".join([n,t,a,b])))
    for name, path, splits in [
        ("r1","qlora-v1/step-500",["oral2"]),
        ("r2","qlora-v2/step-400",["oral2","test","legacy"])
    ]:
        model.set_adapter(name)
        for split in splits:
            examples={"oral2":rows("test",OUT),"test":rows("test"),"legacy":legacy}[split]
            out=WORK/path/(split+"-scores.jsonl")
            print(name,split,flush=True)
            if out.exists():
                done=[json.loads(s) for s in out.read_text(encoding="utf8").splitlines()]
                assert [x["text"] for x in done]==[x["text"] for x in examples]
                continue
            evaluate(model,tok,examples,out,8)

if __name__=="__main__":run()
