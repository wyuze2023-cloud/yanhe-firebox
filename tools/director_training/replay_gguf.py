"""Cold-start replay with APK assets and matching b13343 llama-completion flags."""
import json,subprocess,time
from corpus import WORK, ROOT
from compare_v3 import examples, rubric, V3, read
from corpus_v3 import STORIES

assets=ROOT/"app/src/main/assets/director"
def generate(text):
    system=(assets/"show-v2.txt").read_text(encoding="utf8").strip()
    grammar=(assets/"show-v2.gbnf").read_text(encoding="utf8").strip()
    prompt=f"<|im_start|>system\n{system}<|im_end|>\n<|im_start|>user\n{text}<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"
    start=time.monotonic()
    r=subprocess.run([str(WORK/"llama-b13343-bin-win-cpu-x64/llama-completion.exe"),"-m",str(WORK/"yanhe-r3.gguf"),
        "-c","1024","-n","80","-t","4","--temp","0","--seed","42","--no-conversation","--no-display-prompt",
        "--no-warmup","--simple-io","--device","none","-ngl","0","--grammar",grammar,"-p",prompt],
        capture_output=True,timeout=60)
    if r.returncode:raise RuntimeError(r.stderr.decode(errors="replace")[-1300:])
    return r.stdout.decode().strip().removesuffix("[end of text]").strip(),round(time.monotonic()-start,2)

if __name__=="__main__":
    sets=examples()
    art=[next(x for x in sets["art"] if x["group"]==s and x["count"]==n) for s,*_ in STORIES for n in (4,6)]
    groups={"legacy":sets["legacy"],"art":art,"correction":sets["correction"][:8],"oral2":sets["oral2"][:12],"free":sets["free"]}
    for split,rows in groups.items():
        path=WORK/("gguf3-"+split+".jsonl")
        prev=read(path) if path.exists() else []
        assert [x["text"] for x in prev]==[x["text"] for x in rows[:len(prev)]]
        ref={x["text"]:x for x in read(V3/(split+"-scores.jsonl"))}
        for row in rows[len(prev):]:
            raw,elapsed=generate(row["text"])
            score,simple=rubric(split)(raw,row)
            with path.open("a",encoding="utf8") as f:
                f.write(json.dumps(dict(**row,raw=raw,score=score,program=simple,nf4=ref[row["text"]]["score"],seconds=elapsed),ensure_ascii=False)+"\n")
            print(split,elapsed,raw,flush=True)
