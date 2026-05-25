import json
import shutil
from pathlib import Path

# Reset active model
shutil.copy("data/initial_model.json", "data/active_model.json")
print("Reset active_model.json from initial_model.json")

# Reset state tasks and results
state_path = Path("data/state.json")
if state_path.exists():
    state = json.loads(state_path.read_text())
    state["tasks"] = {}
    state["results"] = {}
    state_path.write_text(json.dumps(state, indent=2))
    print("Cleared tasks and results in state.json, keeping devices.")
