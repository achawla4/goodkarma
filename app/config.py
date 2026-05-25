from pathlib import Path


BASE_DIR = Path(__file__).resolve().parent.parent
DATA_DIR = BASE_DIR / "data"
STATE_PATH = DATA_DIR / "state.json"

DEFAULT_TASK_COUNT = 12
TASK_LEASE_SECONDS = 30 * 60
MAX_RESULT_UPDATE_VALUES = 2048
