"""Blind text-only comparison; new creative prompts do not have a target script."""
import json
from corpus import WORK, DATA
from corpus_v2 import OUT as PRIOR
from corpus_v3 import OUT,read
from protocol import score
from rubric_v3 import art_score,open_score

V2=WORK/"qlora-v2/step-400"
V3=WORK/"qlora-v3/step-600"
FREE=[
 "我想要一场从深海到黎明的烟花秀，开始有点孤独，最后要有一种太阳冲破海面的感觉",
 "在海边向她告白，先听海浪，再送她一颗金色的心",
 "想看雪夜的月亮，放慢一点，别用金色",
 "像在外太空漂浮那样，土星从面前滑过去",
 "排六发，先是晚霞，然后天慢慢变黑，最后只剩星河",
 "想起奶奶家秋天的稻田，轻一点，别着急",
 "四朵就好，蓝色的开场，金色收尾，好像冰雪融化了",
 "毕业那天我们从安静到欢呼，最后来个金色千轮",
 "给我讲一段从相遇到告别的故事",
 "一场蓝色的雷暴，排紧一点，要像大海发怒一样",
 "只有三发，过年很热闹，但我想看慢慢绽放的",
 "星河开场金雨收尾中间交给你五发先慢后快"
]

def examples():
    legacy=[]
    for line in (WORK/"12.tsv").read_text(encoding="utf8").splitlines():
        text,n,t,a,b,_=line.split("\t")
        legacy.append(dict(text=text,target="|".join([n,t,a,b])))
    return {"art":read(OUT/"art.jsonl"),"correction":read(OUT/"correction.jsonl"),
            "free":[dict(text=t,target="") for t in FREE],"oral2":read(PRIOR/"test.jsonl"),
            "test":read(DATA/"test.jsonl"),"legacy":legacy}

def rubric(split):
    return {"art":art_score,"free":open_score}.get(split,score)

def run():
    from evaluate import evaluate
    from train import load,PeftModel
    tok,base=load()
    model=PeftModel.from_pretrained(base,V2,adapter_name="r2")
    model.load_adapter(V3,adapter_name="r3")
    for name,path in [("r2",V2),("r3",V3)]:
        model.set_adapter(name)
        for split,group in examples().items():
            out=path/(split+"-scores.jsonl")
            print(name,split,flush=True)
            if out.exists():
                assert [x["text"] for x in read(out)]==[x["text"] for x in group]
                continue
            evaluate(model,tok,group,out,8,rubric(split))

if __name__=="__main__":run()
