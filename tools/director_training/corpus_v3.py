"""R3. Original direction notes and palettes for the existing 26 cues."""
import hashlib, json, random, re
from corpus import WORK, DATA, CN, TEMPO, alias, motif
from corpus_v2 import OUT as PRIOR, CAT, make
from protocol import parse

OUT=WORK/"corpus-v3"
# Each line gives six storyboard beats. Shorter edits retain the central image.
BEATS={3:[0,2,5],4:[0,2,4,5],5:[0,1,2,4,5],6:list(range(6))}
# title, pace, training ideas, held-out ideas, opening through coda, signature
STORIES=[
 ("海上日出",1,"深海到日出/海上黎明/海面破晓/夜海渐渐被晨光照亮",
  "在海底等太阳升起/黑漆漆的大海慢慢亮成金色",
  "蓝柳,星河,蓝环 蓝球,蓝土星,蓝菊 潮汐 金牡丹,棱镜,金菊 皇冠,金棕榈 金雨,金千轮", "潮汐"),
 ("暮色入夜",0,"金色落日变成星空/从晚霞到深夜/夕阳西下夜幕降临/黄昏走进夜色",
  "把夕阳一点点收进银河/晚霞退去天上只剩星星",
  "金牡丹,金球,金菊 金柳,金棕榈 棱镜 蓝环,蓝土星 蓝柳,蓝菊 星河", "星河"),
 ("冰原月色",0,"冰川月光/安静的雪夜/清冷的冬夜/冰雪世界",
  "月光洒在冻结的湖上/下雪的晚上很安静",
  "蓝球,蓝土星,星河 蓝牡丹,蓝菊 蓝环 星河,蓝分裂 蓝菊,蓝土星,蓝球 蓝柳,潮汐", "蓝环"),
 ("金秋丰收",1,"金秋丰收/麦浪和秋天/金色稻田/满地金黄的丰收季",
  "麦子熟了风吹过田野/秋天满山遍野的金黄",
  "金球,金环,金菊 金牡丹,棱镜 金棕榈 金分裂,皇冠 金柳,金菊,金环 金雨", "金雨"),
 ("告白",0,"浪漫告白/求婚/从暗恋到相爱/纪念我们的爱情",
  "想对喜欢的人表白/送给爱人的结婚纪念日",
  "星河,蓝柳,蓝球 蓝菊,蓝土星,潮汐 蓝环,双螺旋 金柳,金球 金牡丹,金菊,金环 金心", "金心"),
 ("星际远航",1,"宇宙探险/银河旅行/飞向外太空/星际航行",
  "搭飞船去看行星/在宇宙里穿过星群",
  "星河,蓝环 蓝球,蓝菊 蓝土星 蓝牡丹,蓝柳 蓝分裂,蓝环,蓝菊 双螺旋,星河", "蓝土星"),
 ("新年庆典",2,"新年狂欢/热闹的春节/跨年庆典/过年要喜庆热烈",
  "除夕夜敲响新年钟声/新春到了热热闹闹庆祝一下",
  "金球,金菊,金环 金柳,金棕榈,金分裂 金牡丹 金环,金菊,棱镜 皇冠,金分裂 金千轮", "金千轮"),
 ("风暴",2,"海上雷暴/狂风暴雨/暴风雨来袭/惊涛骇浪",
  "海上闪电接着打雷/风浪越来越猛的一场大雨",
  "蓝球,蓝环,星河 蓝柳,蓝菊 潮汐 蓝土星,蓝牡丹 蓝分裂,蓝菊 蓝千轮", "潮汐")
]

def story(r,g,n,held,variant):
    label,t,ideas,tests,beats,signature=STORIES[g]
    options=[beats.split()[j].split(",") for j in BEATS[n]]
    while True:
        shots=[r.choice(pool) for pool in options]
        if len(set(map(motif,shots)))==n:break
    idea=r.choice((tests if held else ideas).split("/"))
    chunks=[r.choice(["我想看","请排一场","来点","做个",""])+idea,
            r.choice(["总共","排","一共",""])+r.choice([CN[n],str(n)])+r.choice(["发","朵","个烟花"])]
    constraints={}
    if variant in (1,3):
        idx=0 if variant==1 else -1
        chunks.append(alias(shots[idx],r)+("打头" if idx==0 else "压轴"))
        constraints["first" if idx==0 else "last"]=shots[idx]
    if variant==2:
        t=r.choice([i for i in range(3) if i!=t])
        chunks.append(r.choice([["慢慢放","舒缓一点"],["渐快","越放越快"],["节奏紧凑","快点放"]][t]))
        constraints["tempo"]=TEMPO[t]
    if not held and r.random()<.18 and not constraints:chunks.pop()
    r.shuffle(chunks)
    text=r.choice(["","，"," "]).join(chunks)
    return dict(text=text,target="|".join([str(n),TEMPO[t],shots[0],shots[-1],*shots[1:-1]]),
                count=n,shots=shots,tempo=TEMPO[t],group=label,signature=signature,explicit=constraints)

def correction(r,n,held):
    row=make(r,2,n,False)
    a,b=alias(row["shots"][0],r),alias(row["shots"][-1],r)
    x=alias(r.choice([c for c in CAT if motif(c) not in map(motif,row["shots"])]),r)
    clause=r.choice([f"本想让{x}先出场我改主意了让{a}先出场",f"起头我说{x}来着口误其实要{a}"] if held else
        [f"开头是{x}吗说错了是{a}",f"我说的第一发{x}不算用{a}",f"第一朵想用{x}算了还是{a}",f"首发本来是{x}改主意用{a}",f"开头{x}口误应该是{a}"])
    chunks=[clause,r.choice([f"{b}压轴",f"最后放{b}"]),CN[n]+r.choice(["发","朵"]),row["tempo"]]
    r.shuffle(chunks)
    row.update(text=r.choice(["","，"," "]).join(chunks),group="correction")
    return row

def read(p):
    return [json.loads(x) for x in p.read_text(encoding="utf8").splitlines()]

def main():
    OUT.mkdir(exist_ok=True)
    def key(t):return re.sub(r"[\s,，。！？、.]+","",t)
    used={key(x["text"]) for d in (DATA,PRIOR) for p in d.glob("*.jsonl") for x in read(p)}
    used.update(key(x.split("\t")[0]) for x in (WORK/"12.tsv").read_text(encoding="utf8").splitlines())
    for split,size,fix,seed in [("art",128,0,331),("correction",0,32,332),("dev",64,16,333),("train",2048,352,334)]:
        r=random.Random(seed)
        rows=[]
        for i in range(size+fix):
            for _ in range(200):
                row=story(r,i%8,3+i//8%4,split=="art",i//32%4) if i<size else correction(r,3+i%4,split=="correction")
                if key(row["text"]) not in used:break
            else:raise ValueError(i)
            used.add(key(row["text"]))
            rows.append(row)
        if split=="train":
            rows.extend(r.sample(read(PRIOR/"train.jsonl"),1200))
        r.shuffle(rows)
        for row in rows:
            assert parse(row["target"]).split("|")==[row["tempo"],*row["shots"]]
            if "signature" in row:assert row["signature"] in row["shots"]
        data="".join(json.dumps(x,ensure_ascii=False)+"\n" for x in rows).encode()
        p=OUT/(split+".jsonl")
        if p.exists() and p.read_bytes()!=data:raise ValueError(p)
        p.write_bytes(data)
        print(split,len(rows),hashlib.sha256(data).hexdigest())

if __name__=="__main__":main()
