"""Report per-group strict accuracy and changes using saved generations."""
import json
from collections import Counter
from corpus import WORK
from corpus_v2 import GROUPS
from protocol import score

def read(version,split):
    root=WORK/("qlora-v1/step-500" if version==1 else "qlora-v2/step-400")
    data=[json.loads(line) for line in (root/(split+"-scores.jsonl")).read_text(encoding="utf8").splitlines()]
    assert len(data)=={"oral2":128,"test":100,"legacy":12}[split]
    for row in data:
        assert score(row["raw"],row)==(row["score"],row["program"])
    return data

if __name__=="__main__":
    for split in ["oral2","test","legacy"]:
        before,after=[read(v,split) for v in (1,2)]
        assert [(x["text"],x["target"]) for x in before]==[(x["text"],x["target"]) for x in after]
        print(split)
        for rows in [before,after]:
            print(dict(sum((Counter(row["score"]) for row in rows),Counter())))
        print("transitions",Counter((x["score"]["all"],y["score"]["all"]) for x,y in zip(before,after)))
        if split=="oral2":
            for group in GROUPS:
                print(group,*[sum(x["score"]["all"] for x in rows if x["group"]==group) for rows in [before,after]])
