import argparse
import random
import time
import requests

def post_json(url: str, payload: dict, token: str | None = None) -> dict:
    headers = {"Authorization": f"Bearer {token}"} if token else {}
    response = requests.post(url, json=payload, headers=headers, timeout=10)
    response.raise_for_status()
    return response.json()

def train_model(weights: list[float], bias: float, shard_data: list[dict], max_steps: int, lr: float) -> tuple[list[float], float, float, float]:
    w = list(weights)
    b = bias
    num_samples = len(shard_data)
    num_params = len(w)
    
    first_loss = 0.0
    last_loss = 0.0
    
    for step in range(max_steps):
        grad_w = [0.0] * num_params
        grad_b = 0.0
        loss = 0.0
        
        for sample in shard_data:
            x = sample["x"]
            y = sample["y"]
            
            pred = sum(xv * wv for xv, wv in zip(x, w)) + b
            error = pred - y
            loss += error * error
            
            grad_b += error
            for i in range(num_params):
                grad_w[i] += error * x[i]
                
        if num_samples > 0:
            loss /= num_samples
            grad_b = (2.0 * grad_b) / num_samples
            grad_w = [(2.0 * gw) / num_samples for gw in grad_w]
            
        b -= lr * grad_b
        w = [wv - lr * gw for wv, gw in zip(w, grad_w)]
        
        last_loss = loss
        if step == 0:
            first_loss = loss
            
    return w, b, first_loss, last_loss

def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--server", default="http://127.0.0.1:5000")
    parser.add_argument("--devices", type=int, default=2)
    parser.add_argument("--rounds", type=int, default=5)
    parser.add_argument("--steps", type=int, default=100)
    parser.add_argument("--lr", type=float, default=0.05)
    args = parser.parse_args()

    print(f"Registering {args.devices} devices...")
    clients = []
    for index in range(args.devices):
        client = post_json(
            f"{args.server}/api/devices/register",
            {
                "name": f"Lava Play Ultra Sim {index + 1}",
                "device_class": "B0",
                "ram_mb": 6144,
                "battery_mah": 5000,
                "runtime": "simulator",
            },
        )
        clients.append(client)

    for r in range(1, args.rounds + 1):
        round_id = f"round_{r:04d}"
        print(f"\n--- Starting Round {r} ({round_id}) ---")
        
        # Seed tasks for this round
        print(f"Seeding tasks for {round_id}...")
        post_json(f"{args.server}/api/admin/seed", {"count": args.devices, "round_id": round_id})
        
        # Run heartbeat and task requests for each client
        for client in clients:
            token = client["token"]
            post_json(
                f"{args.server}/api/devices/heartbeat",
                {"charging": True, "wifi": True, "battery_percent": 96, "thermal": "normal"},
                token,
            )
            
            # Fetch next task
            response = requests.get(
                f"{args.server}/api/tasks/next",
                headers={"Authorization": f"Bearer {token}"},
                timeout=10,
            )
            response.raise_for_status()
            task = response.json().get("task")
            if not task:
                print(f"{client['device_id']}: no task available")
                continue
                
            payload = task.get("payload", {})
            weights = payload.get("weights", [])
            bias = payload.get("bias", 0.0)
            shard_data = payload.get("shard_data", [])
            
            print(f"{client['device_id']}: assigned {task['task_id']} ({task['dataset_shard_id']})")
            print(f"  Training locally on {len(shard_data)} samples...")
            
            # Train locally
            updated_w, updated_b, first_loss, last_loss = train_model(
                weights, bias, shard_data, args.steps, args.lr
            )
            
            print(f"  Loss: {first_loss:.6f} -> {last_loss:.6f}")
            
            # Submit result
            update = updated_w + [updated_b]
            result = post_json(
                f"{args.server}/api/tasks/{task['task_id']}/result",
                {
                    "metrics": {
                        "steps": args.steps,
                        "loss_before": first_loss,
                        "loss_after": last_loss,
                        "battery_delta_percent": 0,
                        "thermal": "normal",
                        "runtime": "simulator-python-training",
                    },
                    "update": update,
                },
                token,
            )
            print(f"  Submitted: {result['status']}")

        # Trigger round aggregation
        print(f"Aggregating {round_id}...")
        try:
            aggregate = post_json(f"{args.server}/api/rounds/{round_id}/aggregate", {})
            val_loss = aggregate.get("validation_loss")
            print(f"Round {r} Aggregation Result:")
            print(f"  Accepted updates: {aggregate.get('accepted_results')}")
            print(f"  Central Validation Loss (MSE): {val_loss:.6f}")
        except Exception as e:
            print(f"  Aggregation failed: {e}")

if __name__ == "__main__":
    main()
