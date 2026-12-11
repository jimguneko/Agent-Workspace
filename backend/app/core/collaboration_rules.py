"""Pure validation rules for collaboration runs (v1.2, Group B item 5).

Mirrors the Android checks in
``domain/usecase/CollaborationUseCase.kt`` / ``CollaborationViewModel.kt``.
No I/O here — the API layer calls these and turns a failure into 400.
Execution itself is Solo-side (Android): the backend has no per-agent
adapter dispatch yet (same as the queue ``run_job`` placeholder in
``app/main.py``), so these endpoints persist runs + steps that the
Android client records; they never invent a step output.
"""
from __future__ import annotations

MODES = ("commander", "a2a_relay", "parallel", "review")
RUN_STATUSES = ("running", "done", "failed")
STEP_STATUSES = ("pending", "running", "done", "failed")

MIN_ROUNDS = 1
MAX_ROUNDS = 3
DEFAULT_ROUNDS = 2
MAX_TASK_CHARS = 2000


def validate_run(mode: str, task: str, rounds: int, commander_id=None,
                 agent_ids=None, author_id=None, reviewer_id=None):
    """Return (ok, reason). ``reason`` is None when ok."""
    if mode not in MODES:
        return False, f"Unknown mode: {mode}"
    if not task or not task.strip():
        return False, "Task must not be blank"
    if len(task) > MAX_TASK_CHARS:
        return False, f"Task is too long (max {MAX_TASK_CHARS} chars)"
    if not (MIN_ROUNDS <= rounds <= MAX_ROUNDS):
        return False, f"rounds must be {MIN_ROUNDS}..{MAX_ROUNDS}"
    if mode == "commander" and commander_id is None:
        return False, "commander_id is required for commander mode"
    if mode == "a2a_relay" and len(agent_ids or []) < 2:
        return False, "a2a_relay needs at least 2 agents, in order"
    if mode == "parallel" and len(agent_ids or []) < 1:
        return False, "parallel needs at least 1 agent"
    if mode == "review":
        if author_id is None or reviewer_id is None:
            return False, "review needs author_id and reviewer_id"
        if str(author_id) == str(reviewer_id):
            return False, "reviewer must differ from the author (4-eyes)"
    return True, None


def validate_step(status: str, output=None, error=None):
    """Return (ok, reason). A failed step must carry a short error code."""
    if status not in STEP_STATUSES:
        return False, f"Unknown step status: {status}"
    if status == "failed" and not error:
        return False, "A failed step needs an error code"
    return True, None
