"""Fixed rubric for theme adherence. Never score unspecified shots by exact match."""
from corpus import COLD, WARM
from protocol import parse

# Dominant colors from the first applicable OfflineAiFireworkPresets entry.
# Double helix has a cool primary and a warm accent. Prism is amber.
def temperature(name):
    if name in COLD: return "C"
    if name in WARM or name=="棱镜":return "W"
    raise ValueError(name)

def art_score(raw,row):
    fields=raw.strip().split("|")
    bits={"count":fields[0]==str(row["count"]),"valid":False,"requests":False,
          "palette":False,"signature":False,"pace":False,"all":False}
    try:
        simple=parse(raw)
    except ValueError:
        return bits,None
    tempo,*names=simple.split("|")
    colors="".join(map(temperature,names))
    theme=row["group"]
    if theme in ("海上日出","告白"):
        palette=colors.startswith("C") and colors.endswith("W") and "WC" not in colors
    elif theme=="暮色入夜":
        palette=colors.startswith("W") and colors.endswith("C") and "CW" not in colors
    elif theme in ("金秋丰收","新年庆典"):
        palette="C" not in colors
    elif theme in ("冰原月色","星际远航","风暴"):
        palette="W" not in colors
    else:raise ValueError(theme)
    actual=dict(first=names[0],last=names[-1],tempo=tempo)
    bits.update(valid=True,requests=bits["count"] and all(actual[k]==v for k,v in row["explicit"].items()),
                palette=palette,signature=row["signature"] in names,pace=tempo==row["tempo"])
    bits["all"]=all(v for k,v in bits.items() if k!="all")
    return bits,simple

def open_score(raw,row):
    try:
        return {"valid":True},parse(raw)
    except ValueError:
        return {"valid":False},None
