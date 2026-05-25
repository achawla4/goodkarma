from app.coordinator import seed_tasks
from app.storage import JsonStore


def main() -> None:
    store = JsonStore()

    def mutate(state):
        return seed_tasks(state)

    created = store.update(mutate)
    print(f"created {created} tasks")


if __name__ == "__main__":
    main()
