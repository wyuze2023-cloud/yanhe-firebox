"""Merge the trained R3 PEFT adapter into original BF16 language weights."""
import hashlib,json,os,shutil
os.environ["HF_HUB_OFFLINE"]="1"
from corpus import WORK
import torch
from peft import PeftModel
from transformers import Qwen3_5ForCausalLM
from safetensors.torch import load_file

adapter=WORK/"qlora-v3/step-600"
dest=WORK/"r3-merged"
torch.set_num_threads(6)
with (adapter/"adapter_model.safetensors").open("rb") as f:
    assert hashlib.file_digest(f,"sha256").hexdigest()=="708f87ded919ce83cfb7ab24652982f66d4a25b7fafb6080c439c69920401714"
model=Qwen3_5ForCausalLM.from_pretrained(WORK/"text-only",dtype=torch.bfloat16)
peft=PeftModel.from_pretrained(model,adapter)
layers=[(name,m) for name,m in peft.named_modules() if hasattr(m,"lora_A") and "default" in m.lora_A]
assert len(layers)==45
print("adapter layers",len(layers),flush=True)
original=[m.base_layer.weight[::64,::64].clone() for _,m in layers]
merged=peft.merge_and_unload(safe_merge=True)
changed=sum(not torch.equal(a,m.base_layer.weight[::64,::64]) for a,(_,m) in zip(original,layers))
assert changed==len(layers),changed
merged.save_pretrained(dest,safe_serialization=True)
for file in ("LICENSE","tokenizer.json","tokenizer_config.json","chat_template.jinja"):
    shutil.copy2(WORK/"base"/file,dest/file)
print("merged",changed,flush=True)
