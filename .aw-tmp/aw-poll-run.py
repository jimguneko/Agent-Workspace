import json, sys, time, urllib.request
sys.path.insert(0, "/opt/muse/skills/custom-connector-setup/bin")
from dynamic_credentials import add_surrogate_to_request, read_json_response
API = "https://api.github.com"
OWNER, REPO = "switchchange", "Agent-Workspace"
ALLOWED = ["api.github.com"]
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args): raise RuntimeError("redirect refused")
def call(method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(API + path, data=data, method=method)
    req.add_header("Accept", "application/vnd.github+json")
    add_surrogate_to_request(req, "custom.github", allowed_hosts=ALLOWED)
    with urllib.request.build_opener(NoRedirect()).open(req, timeout=60) as resp:
        return read_json_response(resp)
head = sys.argv[1]
deadline = time.time() + 25*60
run = None
while time.time() < deadline:
    runs = call("GET", f"/repos/{OWNER}/{REPO}/actions/runs?per_page=10")
    for r in runs["workflow_runs"]:
        if r["head_sha"] == head:
            run = r; break
    if run:
        print(f"run {run['id']} status={run['status']} conclusion={run['conclusion']} url={run['html_url']}", flush=True)
        if run["status"] == "completed":
            break
    else:
        print("run not listed yet", flush=True)
    time.sleep(60)
if run is None:
    print("NO RUN FOUND for head", head); sys.exit(2)
jobs = call("GET", f"/repos/{OWNER}/{REPO}/actions/runs/{run['id']}/jobs?per_page=10")
for j in jobs["jobs"]:
    print(f"job {j['id']} {j['name']}: {j['status']} / {j['conclusion']}", flush=True)
    for s in j.get("steps", []):
        if s["conclusion"] not in (None, "success", "skipped"):
            print(f"  failed step: {s['name']} -> {s['conclusion']}", flush=True)
print(json.dumps({"run_id": run["id"], "status": run["status"], "conclusion": run["conclusion"], "url": run["html_url"]}))
sys.exit(0 if run["conclusion"] == "success" else 1)
