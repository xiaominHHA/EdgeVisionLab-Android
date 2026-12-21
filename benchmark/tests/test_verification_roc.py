import sys
import unittest
from pathlib import Path
from xml.etree import ElementTree

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from verification_roc import curve, plot, trial_score


def frame(ns, value):
    return dict(accepted_ns=ns, identity_similarity=value,
                identity_status="BELOW_THRESHOLD" if value else "NOT_EVALUATED")


class VerificationTest(unittest.TestCase):
    def test_no_volunteer_no_roc(self):
        self.assertIsNone(curve([.8], []))
        self.assertIsNone(curve([], [.3]))

    def test_ties_and_perfect_separation(self):
        self.assertEqual(curve([.4], [.4])["auc"], .5)
        result = curve([.6, .9], [.2, .4])
        self.assertEqual(result["auc"], 1)
        self.assertEqual(result["points"][2]["frr"], 0)
        ElementTree.fromstring(plot(result))

    def test_pair_requires_continuity(self):
        self.assertIsNone(trial_score([frame(1, ".6"), frame(2, ""), frame(3, ".9")]))
        self.assertIsNone(trial_score([frame(1, ".6"), frame(800000005, ".9")]))
        self.assertEqual(trial_score([frame(1, ".2"), frame(2, ".7"), frame(3, ".9")]), .7)
        with self.assertRaises(ValueError):
            trial_score([frame(1, "nan")])
