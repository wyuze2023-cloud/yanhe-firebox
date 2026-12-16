"""Build the candidate grammar separately from the active APK assets."""
from corpus import SYSTEM, WORK, TEMPO
from corpus_v2 import CAT

def alternatives(values):
    return " | ".join('"'+v+'"' for v in values)

def grammar():
    branches = ['"'+str(n)+'|" tempo' + ' "|" shot'*n for n in range(3,7)]
    return "\n".join(["root ::= "+" | ".join(branches), "tempo ::= "+alternatives(TEMPO),
                      "shot ::= "+alternatives(CAT)])+"\n"

if __name__=="__main__":
    dest=WORK/"qlora-v2"
    (dest/"show-v2.gbnf").write_text(grammar(),encoding="utf8")
    (dest/"show-v2.txt").write_text(SYSTEM,encoding="utf8")
