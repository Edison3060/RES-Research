import re
import unittest
from pathlib import Path


FINAL_JRS = tuple(range(231, 241))
ASSESSED = {"DONE", "IN REVIEW", "BLOCKED"}
RELEASE_EVIDENCE = (
    "production_proof",
    "contract_approval",
    "rescore_tests",
)


def register_statuses(register):
    entries = re.findall(
        r"^\| JR-(\d{3}) \| [^|]+ \| \d+ \| ([^|]+?) \|",
        register,
        re.MULTILINE,
    )
    result = {int(step): status for step, status in entries}
    if len(entries) != 240 or tuple(result) != tuple(range(1, 241)):
        raise ValueError("Expected one ordered register row for every original JR")
    return result


def next_incomplete(statuses):
    return next((step for step in FINAL_JRS if statuses[step] not in ASSESSED), None)


def release_status(evidence):
    return "REVIEW" if all(evidence.get(item) is True for item in RELEASE_EVIDENCE) else "BLOCKED"


class HandoffVerification(unittest.TestCase):
    def test_new_reader_resumes_first_unassessed_final_jr(self):
        docs = Path(__file__).resolve().parents[1]
        register = register_statuses((docs / "STEP-REGISTER.md").read_text(encoding="utf-8"))
        handoff = (docs / "SESSION-24-RELEASE-HANDOFF.md").read_text(encoding="utf-8")
        self.assertIn("work/research-phase-12", handoff)
        for reference in ("STEP-LOG.md", "STEP-REGISTER.md", "SESSION-24-EVIDENCE.md",
                          "SESSION-22-EVIDENCE.md", "SESSION-23-EVIDENCE.md"):
            self.assertIn(f"]({reference}", handoff)
            self.assertTrue((docs / reference).is_file(), reference)
        self.assertNotEqual(register[223], "DONE")
        current = next_incomplete(register)
        assignment = re.search(r"^\*\*Resume assignment\*\* ([^\n]+)$", handoff, re.MULTILINE)
        self.assertIsNotNone(assignment)
        self.assertEqual(assignment.group(1), f"JR-{current}" if current else "COMPLETE")
        register.update({step: "DONE" if step < 238 else "NOT STARTED" for step in FINAL_JRS})
        register[232] = "IN REVIEW"
        register[238] = "IN PROGRESS"
        self.assertEqual(next_incomplete(register), 238)
        register.update({step: "IN REVIEW" for step in range(238, 241)})
        self.assertIsNone(next_incomplete(register))

    def test_missing_release_evidence_remains_blocked(self):
        docs = Path(__file__).resolve().parents[1]
        handoff = (docs / "SESSION-24-RELEASE-HANDOFF.md").read_text(encoding="utf-8")
        recorded = dict(re.findall(r"^\| `(\w+)` \| (BLOCKED|VERIFIED) \|", handoff, re.MULTILINE))
        self.assertEqual(set(recorded), set(RELEASE_EVIDENCE))
        self.assertEqual(release_status({key: value == "VERIFIED" for key, value in recorded.items()}), "BLOCKED")
        complete = dict.fromkeys(RELEASE_EVIDENCE, True)
        self.assertEqual(release_status(complete), "REVIEW")
        for item in RELEASE_EVIDENCE:
            for unsuitable in ({}, {item: False}, {item: "pending"}):
                with self.subTest(item=item, unsuitable=unsuitable):
                    candidate = {key: value for key, value in complete.items() if key != item}
                    candidate.update(unsuitable)
                    before = candidate.copy()
                    self.assertEqual(release_status(candidate), "BLOCKED")
                    self.assertEqual(candidate, before)


if __name__ == "__main__":
    unittest.main()
