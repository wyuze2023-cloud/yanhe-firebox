"""Offline CPU checks with a local llama-server. Run from the repository root."""
from pathlib import Path
import argparse, hashlib, json, subprocess, time, urllib.request, socket

assets = Path("app/src/main/assets/director")
cases = [line.split("|") for line in Path("tools/qwen_cases.txt").read_text("utf8").splitlines()
         if line and not line.startswith("#")]
assert len(cases) == 80
grammar = (assets / "commands.gbnf").read_text("utf8")
system = (assets / "system.txt").read_text("utf8").strip()
groups = {"dev": (0,20), "edit": (20,40), "creative": (40,60), "context": (60,70), "invalid": (70,80)}

def matches(j, expected):
    op, *args = expected.split()
    if op == "拒绝":
        if j["op"] == "询问":
            return True
        if j["op"] != "改":
            return False
        i = j["发"] - 1
        if not 0 <= i < 4:
            return True
        times = [1,6,11,16]
        times[i] += j.get("延时",0)
        return times[0] < 0 or times[-1] > 57 or any(b-a < 3 for a,b in zip(times,times[1:]))
    if j["op"] != op:
        return False
    if op == "新":
        return all(j["节目"][0 if x[0]=="首" else -1]["形"] == x[1:] for x in args)
    if op == "撤销":
        return True
    want = {"op":"改","发":int(args[0])}
    for part in args[1:]:
        if part.startswith("!"):
            continue
        if part[0] in "形色尾位":
            want[part[0]] = part[1:]
        else:
            want[part[:2]] = int(part[2:])
    return j == want

def evaluate(url, item):
    question, expected = item
    prompt = (f"<|im_start|>system\n{system}<|im_end|>\n<|im_start|>user\n共4发，当前第3发。要求："
              f"{question}<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n")
    data = dict(prompt=prompt, grammar=grammar, temperature=0, n_predict=220, cache_prompt=True,
                seed=42, stop=["<|im_end|>"])
    req = urllib.request.Request(url+"/completion", json.dumps(data).encode(), {"Content-Type":"application/json"})
    with urllib.request.urlopen(req, timeout=90) as r:
        reply = json.load(r)
    raw = reply["content"].strip()
    try:
        ok = matches(json.loads(raw), expected)
    except (ValueError, KeyError, IndexError, TypeError):
        ok = False
    return dict(question=question,expected=expected,raw=raw,ok=ok,tokens=reply.get("tokens_predicted"))

if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("server")
    p.add_argument("model")
    p.add_argument("out",type=Path)
    p.add_argument("--dev",action="store_true")
    args=p.parse_args()
    args.out.mkdir(parents=True,exist_ok=True)
    with open(args.model,"rb") as model:
        if hashlib.file_digest(model,"sha256").hexdigest() != "cd70221bebaee0503e0f6717e174250cd7825aa88438b3aabec9ad55731d9bb1":
            raise ValueError("Wrong model")
    with socket.socket() as sock:
        sock.bind(("127.0.0.1",0))
        port=sock.getsockname()[1]
    url=f"http://127.0.0.1:{port}"
    with (args.out/"server.log").open("w") as log:
        proc=subprocess.Popen([args.server,"-m",args.model,"--host","127.0.0.1","--port",str(port),
            "-t","6","-c","1024","-np","1","--no-warmup","--no-webui"],stdout=log,stderr=log)
        try:
            for _ in range(120):
                if proc.poll() is not None:
                    raise RuntimeError("See server.log")
                try:
                    urllib.request.urlopen(url+"/health", timeout=2).close()
                    break
                except OSError:
                    time.sleep(.5)
            for name,(a,b) in groups.items():
                with (args.out/(name+".jsonl")).open("w",encoding="utf8") as f:
                    count=0
                    for item in cases[a:b]:
                        row=evaluate(url,item)
                        print(json.dumps(row,ensure_ascii=False),file=f,flush=True)
                        count+=row["ok"]
                    print(name,count,b-a,flush=True)
                if args.dev:
                    break
        finally:
            proc.terminate()
            proc.wait()
