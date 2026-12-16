import json, unittest
from corpus import DATA, WORK, COLD, WARM
from protocol import parse, score

class ProtocolTests(unittest.TestCase):
    def test_roundtrip_and_isolation(self):
        texts=set()
        if (WORK/"12.tsv").exists():
            texts.update(x.split("\t")[0] for x in (WORK/"12.tsv").read_text(encoding="utf8").splitlines())
        for split,size in [("test",100),("dev",48),("train",2000)]:
            lines=(DATA/(split+".jsonl")).read_text(encoding="utf8").splitlines()
            self.assertEqual(len(lines),size)
            for line in lines:
                x=json.loads(line)
                self.assertNotIn(x["text"],texts)
                texts.add(x["text"])
                self.assertEqual(parse(x["target"]).split("|"),[x["tempo"],*x["shots"]])
                self.assertTrue(score(x["target"],x)[0]["all"])
                self.assertEqual(len(x["shots"]),x["count"])
                if "冷色调" in x["text"]:self.assertTrue(set(x["shots"])<=set(COLD))
                if "暖色调" in x["text"]:self.assertTrue(set(x["shots"])<=set(WARM))
    def test_bad_plans(self):
        for bad in ["","4|舒缓|蓝心|金柳|星河","3|舒缓|蓝心|金心|星河",
                    "3|舒缓|蓝心|金柳|白龙","2|渐快|潮汐|皇冠","3|高速|蓝心|金柳|星河"]:
            with self.assertRaises(ValueError):parse(bad)

if __name__=="__main__":unittest.main()
