"""Existing native UI qualification must admit exact develop dispatch only."""

import ast
from pathlib import Path
from unittest import TestCase

import yaml

SOURCE = "a" * 40
WORKFLOW = Path(__file__).resolve().parents[1] / ".github/workflows/ui-native.yml"


class NativeWorkflowPolicyTest(TestCase):
    @classmethod
    def setUpClass(cls):
        cls.workflow = yaml.load(WORKFLOW.read_text(), Loader=yaml.BaseLoader)

    def enabled(self, job, branch, event, requested, platforms):
        # Conditions use only comparisons/boolean operators and these event inputs.
        condition = self.workflow["jobs"][job]["if"]
        values = {
            "github.ref_name": branch,
            "github.event_name": event,
            "inputs.source_sha": requested,
            "github.sha": SOURCE,
            "inputs.platforms": platforms,
        }
        for name, value in values.items():
            condition = condition.replace(name, repr(value))
        expression = ast.parse(condition.replace("&&", " and ").replace("||", " or "), mode="eval")

        def check(node):
            if isinstance(node, ast.Constant):
                return node.value
            if isinstance(node, ast.BoolOp):
                if isinstance(node.op, ast.And):
                    return all(check(v) for v in node.values)
                if isinstance(node.op, ast.Or):
                    return any(check(v) for v in node.values)
            if isinstance(node, ast.Compare) and len(node.ops) == 1:
                left, right = check(node.left), check(node.comparators[0])
                if isinstance(node.ops[0], ast.Eq):
                    return left == right
                if isinstance(node.ops[0], ast.NotEq):
                    return left != right
            raise AssertionError(f"Unexpected workflow condition: {ast.dump(node)}")

        return check(expression.body)

    def test_develop_requires_exact_manual_source_not_a_release_call(self):
        native = [job for job in self.workflow["jobs"] if job != "dispatch-source"]
        for job in native:
            self.assertFalse(self.enabled(job, "develop", "push", SOURCE, "all"), job)
            self.assertFalse(self.enabled(job, "develop", "workflow_dispatch", "", "all"), job)
            self.assertFalse(self.enabled(job, "develop", "workflow_dispatch", "b" * 40, "all"), job)
            self.assertTrue(self.enabled(job, "develop", "workflow_dispatch", SOURCE, "all"), job)
        validator = self.workflow["jobs"]["dispatch-source"]
        self.assertTrue(self.enabled("dispatch-source", "develop", "workflow_dispatch", "", "all"))
        self.assertFalse(self.enabled("dispatch-source", "stable", "push", "", "all"))
        self.assertIn('"$REQUESTED_SHA" != "$GITHUB_SHA"', validator["steps"][0]["run"])

    def test_manual_linux_dispatch_does_not_queue_windows_or_macos(self):
        self.assertTrue(self.enabled("linux-x64", "develop", "workflow_dispatch", SOURCE, "linux"))
        self.assertTrue(self.enabled("integration", "develop", "workflow_dispatch", SOURCE, "linux"))
        self.assertFalse(self.enabled("windows", "develop", "workflow_dispatch", SOURCE, "linux"))
        self.assertFalse(self.enabled("macos", "develop", "workflow_dispatch", SOURCE, "linux"))

    def test_existing_release_branch_platform_selection_unchanged(self):
        for branch in ("unstable", "testing", "stable"):
            for selection in ("all", "no-macos", "macos"):
                for job in self.workflow["jobs"]:
                    if job == "dispatch-source":
                        continue
                    expected = selection != "no-macos" if job == "macos" else selection != "macos"
                    self.assertEqual(
                        self.enabled(job, branch, "push", "", selection), expected, (branch, selection, job)
                    )
        self.assertEqual(self.workflow["permissions"], {"contents": "read"})
