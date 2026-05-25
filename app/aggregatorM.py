from statistics import mean
import json
from pathlib import Path

def get_text_path() -> Path:
    base_dir = Path(__file__).resolve().parent.parent
    return base_dir / "data" / "text_corpus.txt"

def evaluate_modelM(weights: list, bias: float) -> float:
    # Deterministic character hashing to compute validation loss
    from .coordinatorM import hash_ngram
    text_path = get_text_path()
    if not text_path.exists():
        return 0.0
    with open(text_path, "r", encoding="utf-8", errors="ignore") as f:
        text = f.read(5000) # Use the first 5000 characters for validation
    
    if len(text) < 10:
        return 0.0

    samples = []
    for i in range(5, len(text)):
        context = text[i-5:i]
        target_char = text[i]
        indices = []
        for n in range(2, 5):
            for j in range(len(context) - n + 1):
                ngram = context[j:j+n]
                indices.append(hash_ngram(ngram))
        indices = list(set(indices))
        val = ord(target_char)
        y = (val - 32.0) / 96.0 - 0.5
        samples.append((indices, y))
        
    total_squared_error = 0.0
    for indices, y_true in samples:
        y_pred = bias + sum(weights[idx] for idx in indices)
        error = y_true - y_pred
        total_squared_error += error * error
        
    return total_squared_error / len(samples)

def aggregate_round(state: dict, round_id: str = "round_0001") -> dict:
    from .coordinatorM import load_or_init_model, save_model
    
    accepted = [
        result
        for result in state["results"].values()
        if result.get("round_id") == round_id and result.get("status") == "accepted"
    ]
    
    # Each result["update"] contains {"weights": {str(idx): val}, "bias": val}
    updates = [result["update"] for result in accepted if result.get("update")]
    
    global_model = load_or_init_model()
    
    if not updates:
        val_loss = evaluate_modelM(global_model["weights"], global_model["bias"])
        aggregate = {
            "round_id": round_id,
            "accepted_results": 0,
            "vector": [],
            "validation_loss": val_loss,
            "message": "no accepted updates yet",
        }
    else:
        # Federated average of sparse updates
        old_weights = global_model["weights"]
        old_bias = global_model["bias"]
        
        # Track deltas for each index: {idx: [delta1, delta2, ...]}
        index_deltas = {}
        bias_deltas = []
        
        for update in updates:
            client_weights = update.get("weights", {})
            for idx_str, client_val in client_weights.items():
                idx = int(idx_str)
                delta = client_val - old_weights[idx]
                index_deltas.setdefault(idx, []).append(delta)
            
            client_bias = update.get("bias", old_bias)
            bias_deltas.append(client_bias - old_bias)
            
        # Apply average deltas to global weights
        new_weights = list(old_weights)
        for idx, deltas in index_deltas.items():
            new_weights[idx] += sum(deltas) / len(deltas)
            
        new_bias = old_bias + (sum(bias_deltas) / len(bias_deltas) if bias_deltas else 0.0)
        
        # Save updated global model
        global_model["weights"] = new_weights
        global_model["bias"] = new_bias
        save_model(global_model)
        
        val_loss = evaluate_modelM(new_weights, new_bias)
        
        aggregate = {
            "round_id": round_id,
            "accepted_results": len(updates),
            "vector": [], # Sparse update, we omit dense vector output
            "validation_loss": val_loss,
            "message": "sparse federated average over accepted updates",
        }
        
    if "aggregates" not in state:
        state["aggregates"] = []
    state["aggregates"].append(aggregate)
    return aggregate
