import json
import random
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent
DATA_DIR = BASE_DIR / "data"
SHARDS_DIR = DATA_DIR / "shards"

def generate_sample(weights, bias, noise_std=0.05):
    # x is a list of 1024 random floats between -1.0 and 1.0
    x = [random.uniform(-1.0, 1.0) for _ in range(len(weights))]
    # y = sum(x_i * w_i) + bias + noise
    y = sum(x_val * w_val for x_val, w_val in zip(x, weights)) + bias + random.normalvariate(0, noise_std)
    return {"x": x, "y": y}

def main():
    # Ensure directories exist
    SHARDS_DIR.mkdir(parents=True, exist_ok=True)

    # Use a fixed seed for reproducibility
    random.seed(42)

    num_parameters = 1024
    print(f"Generating synthetic dataset for {num_parameters}-parameter linear model...")

    # True model parameters
    true_weights = [random.uniform(-0.5, 0.5) for _ in range(num_parameters)]
    true_bias = random.uniform(-1.0, 1.0)

    true_model = {
        "weights": true_weights,
        "bias": true_bias
    }

    # Initial (untrained) model parameters - initialized to small random values
    initial_weights = [random.uniform(-0.01, 0.01) for _ in range(num_parameters)]
    initial_bias = 0.0

    initial_model = {
        "weights": initial_weights,
        "bias": initial_bias
    }

    # Generate shards and validation sets
    shard_size = 100
    val_size = 200

    print("Generating Shard 1 (Phone 1)...")
    shard_1 = [generate_sample(true_weights, true_bias) for _ in range(shard_size)]

    print("Generating Shard 2 (Phone 2)...")
    shard_2 = [generate_sample(true_weights, true_bias) for _ in range(shard_size)]

    print("Generating Validation Set...")
    validation = [generate_sample(true_weights, true_bias) for _ in range(val_size)]

    # Write files
    with open(DATA_DIR / "true_model.json", "w", encoding="utf-8") as f:
        json.dump(true_model, f, indent=2)

    with open(DATA_DIR / "initial_model.json", "w", encoding="utf-8") as f:
        json.dump(initial_model, f, indent=2)

    with open(SHARDS_DIR / "shard_0001.json", "w", encoding="utf-8") as f:
        json.dump(shard_1, f, indent=2)

    with open(SHARDS_DIR / "shard_0002.json", "w", encoding="utf-8") as f:
        json.dump(shard_2, f, indent=2)

    with open(DATA_DIR / "validation.json", "w", encoding="utf-8") as f:
        json.dump(validation, f, indent=2)

    print("Successfully generated all dataset shards and model files!")

if __name__ == "__main__":
    main()
