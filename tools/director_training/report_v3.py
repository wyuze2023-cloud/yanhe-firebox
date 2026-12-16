"""Check frozen inputs, cue validity and held-out metrics for both versions."""
from collections import Counter
from compare_v3 import V2,V3,examples,read,rubric
from corpus_v3 import STORIES

def report():
    for split,group in examples().items():
        pairs=[]
        for path in [V2,V3]:
            data=read(path/(split+"-scores.jsonl"))
            assert len(group)==len(data)
            for row,x in zip(group,data):
                assert all(x[k]==v for k,v in row.items())
                assert rubric(split)(x["raw"],row)==(x["score"],x["program"])
            pairs.append(data)
            print(split,path.parent.name,{k:sum(row["score"][k] for row in data) for k in data[0]["score"]})
        if split=="art":
            for story,*_ in STORIES:
                print(story,*[sum(x["score"]["all"] for x in data if x["group"]==story) for data in pairs])
            for k in ["first","last","tempo"]:
                print("explicit",k,*[sum(x["score"]["requests"] for x in data if k in x["explicit"]) for data in pairs])
            for data in pairs:
                print("unique",len({x["program"] for x in data if x["program"]}))
        if split!="free":
            print(Counter((a["score"]["all"],b["score"]["all"]) for a,b in zip(*pairs)))

if __name__=="__main__":report()
