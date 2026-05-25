import json
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent
DATA_DIR = BASE_DIR / "data"
VALIDATION_PATH = DATA_DIR / "validation.json"

def load_validation_data():
    if not VALIDATION_PATH.exists():
        raise FileNotFoundError(f"Validation data not found at {VALIDATION_PATH}. Run scripts/generate_dataset.py first.")
    with open(VALIDATION_PATH, "r", encoding="utf-8") as f:
        return json.load(f)

def evaluate_model(weights: list[float], bias: float, data: list[dict] = None) -> float:
    if data is None:
        data = load_validation_data()
    
    total_squared_error = 0.0
    for sample in data:
        x = sample["x"]
        y_true = sample["y"]
        
        # Calculate prediction: y = sum(x_i * w_i) + bias
        y_pred = sum(x_val * w_val for x_val, w_val in zip(x, weights)) + bias
        
        # Squared error
        error = y_true - y_pred
        total_squared_error += error * error
        
    return total_squared_error / len(data)

def main():
    print("Running evaluation baseline check...")
    try:
        data = load_validation_data()
        print(f"Loaded {len(data)} validation samples.")
        
        # Evaluate initial model
        with open(DATA_DIR / "initial_model.json", "r", encoding="utf-8") as f:
            initial = json.load(f)
        initial_mse = evaluate_model(initial["weights"], initial["bias"], data)
        print(f"Initial Model MSE: {initial_mse:.6f}")
        
        # Evaluate true model
        with open(DATA_DIR / "true_model.json", "r", encoding="utf-8") as f:
            true = json.load(f)
        true_mse = evaluate_model(true["weights"], true["bias"], data)
        print(f"True Model MSE (should be close to noise level ~0.0025): {true_mse:.6f}")
        
    except Exception as e:
        print(f"Evaluation failed: {e}")

if __name__ == "__main__":
    main()
