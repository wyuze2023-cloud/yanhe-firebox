from corpus import COLD, WARM, TEMPO, motif
def parse(raw):
    n,t,a,b,*mid=raw.strip().split("|")
    shots=[a,*mid,b]
    if n not in list("3456") or len(shots)!=int(n) or t not in TEMPO:
        raise ValueError("count or tempo")
    if any(x not in COLD+WARM+["棱镜"] for x in shots):raise ValueError("catalog")
    if len(set(map(motif,shots)))!=len(shots):raise ValueError("duplicate shape")
    return "|".join([t,*shots])

def score(raw,row):
    fields=raw.strip().split("|")
    want=row["target"].split("|")
    result={k:fields[i:i+1]==want[i:i+1] for i,k in enumerate(["count","tempo","first","last"])}
    try:
        simple=parse(raw)
    except ValueError:
        simple=None
    result["valid"]=simple is not None
    result["all"]=all(result.values())
    return result,simple
