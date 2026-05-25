from statistics import mean


def aggregate_round(state: dict, round_id: str = "round_0001") -> dict:
    accepted = [
        result
        for result in state["results"].values()
        if result.get("round_id") == round_id and result.get("status") == "accepted"
    ]
    vectors = [result["update"] for result in accepted if result.get("update")]
    if not vectors:
        # Evaluate current active model if no new updates
        import json
        from pathlib import Path
        from .evaluation import evaluate_model
        
        base_dir = Path(__file__).resolve().parent.parent
        active_path = base_dir / "data" / "active_model.json"
        initial_path = base_dir / "data" / "initial_model.json"
        
        model_data = {"weights": [], "bias": 0.0}
        path_to_load = active_path if active_path.exists() else initial_path
        if path_to_load.exists():
            with open(path_to_load, "r", encoding="utf-8") as f:
                model_data = json.load(f)
        
        val_loss = None
        if model_data.get("weights"):
            val_loss = evaluate_model(model_data["weights"], model_data.get("bias", 0.0))

        aggregate = {
            "round_id": round_id,
            "accepted_results": 0,
            "vector": [],
            "validation_loss": val_loss,
            "message": "no accepted updates yet",
        }
    else:
        width = min(len(vector) for vector in vectors)
        averaged = [mean(vector[index] for vector in vectors) for index in range(width)]
        
        # Separate weights and bias
        weights = averaged[:1024]
        bias = averaged[1024] if len(averaged) > 1024 else 0.0
        
        # Save updated active model parameters
        import json
        from pathlib import Path
        base_dir = Path(__file__).resolve().parent.parent
        active_path = base_dir / "data" / "active_model.json"
        with open(active_path, "w", encoding="utf-8") as f:
            json.dump({"weights": weights, "bias": bias}, f, indent=2)
            
        # Run validation evaluation
        from .evaluation import evaluate_model
        val_loss = evaluate_model(weights, bias)

        aggregate = {
            "round_id": round_id,
            "accepted_results": len(vectors),
            "vector": averaged,
            "validation_loss": val_loss,
            "message": "federated average over accepted prototype updates",
        }
    state["aggregates"].append(aggregate)
    return aggregate
