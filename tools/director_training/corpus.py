"""Deterministic synthetic show plans. Held-out wording never appears in training."""
import json, random, hashlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORK = ROOT / ".pico/qwen2b"
DATA = WORK / "corpus-v1"
SHAPES = "球 环 心 菊 柳 棕榈 土星 牡丹 分裂 千轮".split()
COLD = ["蓝"+s for s in SHAPES] + ["星河","潮汐","双螺旋"]
WARM = ["金"+s for s in SHAPES] + ["皇冠","金雨"]
TEMPO = ["舒缓","渐快","紧凑"]
SYSTEM = """给烟火造梦师编排节目。仅写 发数|节奏|开场|收尾|中间各发，中间按顺序用竖线分隔。共3到6发，不重复造型。节奏选舒缓、渐快、紧凑。造型选金或蓝加球、环、心、菊、柳、棕榈、土星、牡丹、分裂、千轮，或星河、潮汐、双螺旋、皇冠、金雨、棱镜。"""
CN = "零一二三四五六"
LONG = dict(zip(SHAPES,"圆球 圆环 爱心 菊花 柳树 棕榈树 土星 牡丹 分裂 千轮".split()))
def motif(x):
    return x[1:] if x[1:] in SHAPES else x

def alias(x,r):
    if motif(x)==x: return x
    y = r.choice([x[1:], LONG[x[1:]], "心形" if x[1:]=="心" else LONG[x[1:]]])
    return x[0]+r.choice(["","色","色的"])+y

def sample(i,r,split):
    held = split=="test"
    n = 3+i%4
    t = i%3
    num = r.choice([CN[n],str(n)])
    count = num+r.choice(["发","朵","个烟花","个","连发"])
    tempo = r.choice([
        ["舒缓","别太赶","慢悠悠的","慢慢放","节奏放慢","舒缓一点"],
        ["渐快","越放越快","开始慢后面越来越快","先慢后快","一点点加速"],
        ["紧凑","节奏快一点","放快点","快节奏","密集些","快点放"]][t])
    theme = r.randrange(5)
    topic = r.choice([
        ["冰川","深海","月夜","蓝色星空"],["金秋","庆典","暖阳","金色婚礼"],
        ["日出","黎明","破晓","日出海岸"],["暮色","落日入海","黄昏","夕阳下山"],["生日","毕业","周年纪念","新年"]][theme])
    colors = ["冷色调","暖色调","先冷后暖","先暖后冷","冷暖交替"][theme]
    kind=(i//12+i)%10
    plan=[]
    for j in range(n):
        cool = [True,False,j<n//2,j>=n//2,j%2==0][theme]
        options = COLD if cool else WARM
        if held or kind<4: options=COLD+WARM+["棱镜"]
        plan.append(r.choice([x for x in options if motif(x) not in map(motif,plan)]))
    a,b = alias(plan[0],r),alias(plan[-1],r)
    if held:
        speed=r.choice([["别放得太急","每朵之间多等一会"],["后一发比前一发快","从慢到快往上提速"],["间隔尽量短","整个排紧一点"]][t])
        line=[
            f"我想让{a}先登场，{b}放最末，总数{count}，{speed}",
            f"帮忙排上{count}呗{speed}第一朵是{a}第{CN[n]}朵是{b}",
            f"收官我指定{b}，起头给我{a}，{speed}，合起来{count}",
            f"开头别放{b}它留在最后先来{a}总计{count}{speed}",
            f"给朋友看一场{count}的烟花吧，{a}起，{b}落，{speed}"][i%5]
    else:
        first=r.choice([f"从{a}开始",f"{a}开场",f"先看{a}",f"用{a}打头",f"第一朵{a}",f"开头用{a}"])
        last=r.choice([f"末尾放{b}",f"{b}压轴",f"最后用{b}",f"到{b}结束",f"第{CN[n]}朵{b}",f"{b}收尾"])
        chunks=[r.choice(["一共","给我来","想看","总共","帮我排","就放",""])+count,tempo]
        if kind in (0,1,2,3,4,9): chunks.extend([first,last])
        if kind>=4: chunks.append(topic+"主题")
        if kind in (5,6,7,8): chunks.append(colors)
        if kind==6: chunks.append(first)
        if kind==7: chunks.append(last)
        if kind==9:
            wrong=r.choice([x for x in COLD+WARM+["棱镜"] if x not in plan])
            chunks[-2]=r.choice([f"开场不用{wrong}改成{a}",f"先放{wrong}不对换成{a}开场"])
        r.shuffle(chunks)
        line=r.choice(["","，","，"," "]).join(chunks)
    answer="|".join([str(n),TEMPO[t],plan[0],plan[-1],*plan[1:-1]])
    return dict(text=line,target=answer,shots=plan,tempo=TEMPO[t],count=n)

def main():
    DATA.mkdir(exist_ok=True)
    used={x.split("\t")[0] for x in (WORK/"12.tsv").read_text(encoding="utf8").splitlines()} if (WORK/"12.tsv").exists() else set()
    for split,size,seed in [("test",100,901),("dev",48,902),("train",2000,903)]:
        r=random.Random(seed)
        rows=[]
        while len(rows)<size:
            x=sample(len(rows),r,split)
            if x["text"] in used:continue
            used.add(x["text"])
            assert len(set(map(motif,x["shots"])))==x["count"]
            rows.append(x)
        if split=="train":r.shuffle(rows)
        p=DATA/(split+".jsonl")
        p.write_text("".join(json.dumps(x,ensure_ascii=False)+"\n" for x in rows),encoding="utf8")
        print(split,len(rows),hashlib.sha256(p.read_bytes()).hexdigest())
    (DATA/"system.txt").write_text(SYSTEM,encoding="utf8")
if __name__=="__main__":main()
