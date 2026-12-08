"""Fill a separate SQLite database with batches for the NFR-PERF-01 load test.

Usage (from the Stockdate folder):
    python scripts/seed_load_test_data.py                 # creates loadtest/loadtest.db with 10,000 batches
    python scripts/seed_load_test_data.py --batches 20000

It never touches the real stockdate.db unless --allow-main-database is given.
Start the application against the generated file with:
    gradlew bootRun --args="--spring.datasource.url=jdbc:sqlite:loadtest/loadtest.db?foreign_keys=on --stockdate.browser.open=false"
"""

import argparse
import random
import sqlite3
import uuid
from datetime import date, timedelta
from pathlib import Path

PROJECT_DIR = Path(__file__).resolve().parent.parent
SCHEMA = PROJECT_DIR / "src" / "main" / "resources" / "schema.sql"

CATEGORIES = ["Dry goods", "Canned goods", "Dairy", "Fruit and vegetables", "Bakery",
              "Drinks", "Baby food", "Frozen"]
PRODUCTS = {
    "Dry goods": ["Rice", "Pasta", "Lentils", "Chickpeas", "Flour", "Oats", "Sugar", "Coffee"],
    "Canned goods": ["Tuna", "Tomato sauce", "Sweetcorn", "Peaches in syrup", "Sardines", "Beans"],
    "Dairy": ["Milk", "Yogurt", "Cheese", "Butter"],
    "Fruit and vegetables": ["Apples", "Oranges", "Potatoes", "Onions", "Carrots", "Bananas"],
    "Bakery": ["Bread", "Biscuits", "Toast", "Muffins"],
    "Drinks": ["Orange juice", "Water", "Soy drink", "Tea"],
    "Baby food": ["Infant formula", "Fruit puree", "Baby cereal"],
    "Frozen": ["Frozen peas", "Fish fingers", "Frozen spinach"],
}
SHELVES = [f"Shelf {letter}{number}" for letter in "ABCDEF" for number in range(1, 6)]


def days_until_expiration(rng: random.Random) -> int:
    # Roughly what a food bank holds: most stock in date, some close to expiring, a few expired.
    roll = rng.random()
    if roll < 0.05:
        return rng.randint(-30, -1)
    if roll < 0.20:
        return rng.randint(0, 7)
    if roll < 0.35:
        return rng.randint(8, 14)
    return rng.randint(15, 365)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--db", type=Path, default=PROJECT_DIR / "loadtest" / "loadtest.db")
    parser.add_argument("--batches", type=int, default=10_000)
    parser.add_argument("--seed", type=int, default=42, help="random seed, so every run creates the same data")
    parser.add_argument("--allow-main-database", action="store_true")
    args = parser.parse_args()

    if args.db.name == "stockdate.db" and not args.allow_main_database:
        parser.error("refusing to fill the real stockdate.db; use another file or --allow-main-database")

    rng = random.Random(args.seed)
    today = date.today()
    connection = sqlite3.connect(args.db)
    try:
        connection.executescript(SCHEMA.read_text(encoding="utf-8"))
        connection.executemany("INSERT OR IGNORE INTO category(name) VALUES (?)", [(c,) for c in CATEGORIES])
        category_ids = dict(connection.execute("SELECT name, id FROM category"))

        existing = connection.execute("SELECT count(*) FROM batch WHERE active = 1").fetchone()[0]
        missing = max(0, args.batches - existing)
        rows = []
        for _ in range(missing):
            category = rng.choice(CATEGORIES)
            expiration = today + timedelta(days=days_until_expiration(rng))
            rows.append((
                str(uuid.UUID(int=rng.getrandbits(128), version=4)),
                rng.choice(PRODUCTS[category]),
                category_ids[category],
                rng.randint(1, 120),
                rng.choice(SHELVES),
                expiration.isoformat(),
                "USE_BY" if rng.random() < 0.6 else "BEST_BEFORE",
            ))
        connection.executemany("""
            INSERT INTO batch(id, product_name, category_id, quantity, storage_location,
                              expiration_date, expiration_date_type, active)
            VALUES (?, ?, ?, ?, ?, ?, ?, 1)
            """, rows)
        connection.commit()
        total = connection.execute("SELECT count(*) FROM batch WHERE active = 1").fetchone()[0]
    finally:
        connection.close()

    print(f"{args.db}: {existing} active batches before, {missing} added, {total} now.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
