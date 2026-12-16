import re
import unittest
from collections import Counter
from compare_v3 import examples,rubric
from corpus_v3 import OUT,read
from rubric_v3 import art_score

class TestArt(unittest.TestCase):
    def test_reference_and_holdout(self):
        data=examples()
        norm=lambda t:re.sub(r"[，。？！、,.\s]","",t)
        seen={norm(row["text"]) for name in ("train","dev") for row in read(OUT/(name+".jsonl"))}
        for split in ("art","correction","free"):
            for row in data[split]:
                key=norm(row["text"])
                self.assertNotIn(key,seen)
                seen.add(key)
                if split!="free":self.assertTrue(rubric(split)(row["target"],row)[0]["all"])
        self.assertEqual(list(Counter(x["group"] for x in data["art"]).values()),[16]*8)

    def test_artist_can_choose_alternatives(self):
        row=dict(group="海上日出",tempo="渐快",signature="潮汐",count=4,explicit={"first":"蓝环"})
        for raw in ("4|渐快|蓝环|金雨|潮汐|皇冠","4|渐快|蓝环|金柳|星河|潮汐"):
            self.assertTrue(art_score(raw,row)[0]["all"])
        for raw in ("4|渐快|蓝环|金柳|皇冠|潮汐","4|渐快|蓝环|金雨|星河|皇冠",
                    "4|舒缓|蓝环|金雨|潮汐|皇冠","4|渐快|蓝球|金柳|潮汐|金菊","非法"):
            self.assertFalse(art_score(raw,row)[0]["all"])

if __name__=="__main__":unittest.main()
