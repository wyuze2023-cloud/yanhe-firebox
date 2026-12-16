"""R2: balanced counts, unseen oral corrections and coreference."""
import hashlib
import json
import random
import re
from corpus import WORK, DATA, TEMPO, COLD, WARM, CN, alias, motif
from protocol import parse

OUT = WORK / "corpus-v2"
CAT = COLD + WARM + ["棱镜"]
GROUPS = ["forward", "reverse", "change_first", "change_last", "change_count", "change_speed", "plain", "ordinal"]

def make(r, group, n, held):
    order = r.sample(CAT, len(CAT))
    unique = {}
    for name in order:
        unique.setdefault(motif(name), name)
    shots = list(unique.values())[:n]
    a, b, x = [alias(y, r) for y in (shots[0], shots[-1], list(unique.values())[n])]
    k = r.randrange(3)
    speed = r.choice([["舒缓","慢慢来","慢点放","别太赶","放得慢一点"],
                      ["渐快","先慢后快","逐渐加速","越放越快","越来越快"],
                      ["紧凑","放快点","节奏快一点","快节奏","间隔短一点"]][k])
    old = r.choice([t for t in TEMPO if t != TEMPO[k]])
    wrong = CN[r.choice([v for v in range(3,7) if v!=n])]
    count = r.choice([CN[n], str(n)]) + r.choice(["朵","发","个烟花","个","连发"])
    if held:
        plans = [
            [f"{b}别急着用，把它压到最后，先上{a}"],
            [f"别拿{a}来收场，它得排第一，最后给我{b}"],
            [f"第一朵说的是{x}吗，说错了，是{a}",f"压轴我挑{b}"],
            [f"打头的是{a}",f"末尾原来选的{x}作废，代替它的是{b}"],
            [f"本来打算{wrong}发，临时决定放{count}", f"从{a}到{b}"],
            [f"{old}就算了，还是{speed}吧",f"{a}领头，{b}收场"],
            [f"收尾定成{b}吧", f"最开始想看到{a}"],
            [f"第{CN[n]}发我点名{b}", f"排在一号位的是{a}"],
        ]
    else:
        plans = [
            [r.choice([f"开头别放{b}它留在最后先来{a}",f"{b}别开场，留它收尾，第一发{a}",f"不要先放{b}让它压轴先用{a}",f"先别用{b}把它放到末尾{a}打头"])],
            [r.choice([f"{a}不要压轴它放第一发最后来{b}", f"别用{a}收尾，把它排开头，用{b}结束",f"{a}别留到最后它先来压轴{b}"])],
            [r.choice([f"开场用{x}不对换成{a}",f"不要{x}开头改用{a}",f"第一发{x}说错了应该是{a}"]),f"最后用{b}"],
            [f"先放{a}",r.choice([f"压轴用{x}不对改成{b}",f"结尾不要{x}换成{b}",f"最后一发{x}算了还是{b}吧"])],
            [r.choice([f"{wrong}朵说错了是{count}",f"不用{wrong}发了改成{count}",f"原定{wrong}发现在换成{count}"]),f"{a}开头{b}收尾"],
            [r.choice([f"别{old}了换成{speed}",f"刚说{old}改成{speed}",f"{old}不对要{speed}"]),f"先看{a}最后是{b}"],
            [r.choice([f"从{a}开始",f"{a}开场",f"先来{a}"]),r.choice([f"用{b}压轴",f"{b}收尾",f"到{b}结束"])],
            [f"第一朵{a}",f"第{CN[n]}朵{b}"],
        ]
    chunks = plans[group]
    if group != 4: chunks.append(r.choice(["共","总计","一共",""])+count)
    if group != 5: chunks.append(speed)
    r.shuffle(chunks)
    sep = r.choice(["","，"," "])
    line = sep.join(chunks)
    if not sep: line = line.replace("，","")
    target = "|".join([str(n),TEMPO[k],shots[0],shots[-1],*shots[1:-1]])
    return dict(text=line,target=target,shots=shots,tempo=TEMPO[k],count=n,group=GROUPS[group])

def main():
    OUT.mkdir(exist_ok=True)
    def key(s): return re.sub(r"[，。！？、,.\s]", "",s)
    old = [json.loads(l) for p in DATA.glob("*.jsonl") for l in p.read_text(encoding="utf8").splitlines()]
    seen = {key(row["text"]) for row in old}
    seen.update(key(s.split("\t")[0]) for s in (WORK/"12.tsv").read_text(encoding="utf8").splitlines())
    for name, size, seed in [("test",128,811),("dev",64,812),("train",1920,813)]:
        rows=[]
        r=random.Random(seed)
        while len(rows)<size:
            i=len(rows)
            row=make(r,i%8,3+(i//8)%4,name=="test")
            if key(row["text"]) in seen: continue
            seen.add(key(row["text"]))
            rows.append(row)
        if name=="train":
            # Replay selected R1 training examples to preserve thematic requests.
            prior=[json.loads(s) for s in (DATA/"train.jsonl").read_text(encoding="utf8").splitlines()]
            rows.extend(r.sample(prior,480))
        r.shuffle(rows)
        for row in rows:
            assert parse(row["target"]).split("|")==[row["tempo"],*row["shots"]]
        data="".join(json.dumps(x,ensure_ascii=False)+"\n" for x in rows).encode()
        path=OUT/(name+".jsonl")
        if path.exists() and path.read_bytes()!=data: raise ValueError("Refusing to overwrite "+name)
        path.write_bytes(data)
        print(name,len(rows),hashlib.sha256(data).hexdigest())

if __name__=="__main__":main()
