"""Run against a local OrderFlow gateway. Creates uniquely named demo records."""
import concurrent.futures
import json
import os
import time
import urllib.error
import urllib.request
import uuid

BASE = os.getenv("ORDERFLOW_BASE_URL", "http://localhost:8080")
ADMIN_EMAIL = os.getenv("ORDERFLOW_ADMIN_EMAIL", "admin@orderflow.test")
ADMIN_PASSWORD = os.getenv("ORDERFLOW_ADMIN_PASSWORD", "OrderFlowDemo123!")
PASSWORD = "SmokeTest123!"
TAG = uuid.uuid4().hex[:12]
ADDRESS = {"name": "Demo Customer", "street": "1 Demo Street", "city": "Pune", "pin": "411001"}


def call(method, path, data=None, token=None, key=None, status=200):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if key:
        headers["Idempotency-Key"] = key
    if data is not None:
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(
        BASE + "/api" + path, None if data is None else json.dumps(data).encode(),
        headers, method=method,
    )
    try:
        response = urllib.request.urlopen(request, timeout=20)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        raw = response.read()
        assert response.code == status, (method, path, status, response.code, raw[:500])
        return json.loads(raw) if raw else None


def register(label):
    body = {"name": label, "email": f"{label}-{TAG}@orderflow.test", "password": PASSWORD}
    session = call("POST", "/auth/register", body, status=201)
    call("POST", "/auth/register", body, status=409)
    return session["token"]


def available(product):
    return next(item for item in call("GET", "/products/stock") if item["productId"] == product)


def checkout(token, mode, key):
    return call("POST", "/orders", {"address": ADDRESS, "paymentMode": mode},
                token, key, status=202)["orderId"]


def finished(token, order_id):
    deadline = time.monotonic() + 30
    while time.monotonic() < deadline:
        order = call("GET", f"/orders/{order_id}", token=token)
        if order["status"] in {"CONFIRMED", "CANCELLED"}:
            return order
        time.sleep(0.4)
    raise AssertionError(f"Order {order_id} did not reach a terminal state.")


def main():
    admin = call("POST", "/auth/login", {"email": ADMIN_EMAIL, "password": ADMIN_PASSWORD})["token"]
    alice = register("alice")
    bob = register("bob")
    call("GET", "/admin/products", token=alice, status=403)
    call("GET", "/products")
    payload = {"sku": f"TEST-{TAG}", "name": f"Smoke Test {TAG}", "category": "Test",
               "description": "Created by the checkout smoke test.", "price": "99.50", "active": True}
    item = call("POST", "/admin/products", payload, admin, status=201)["id"]
    call("POST", f"/admin/stock/{item}/adjust", {"delta": 1, "reason": f"Smoke test {TAG}"}, admin)
    for customer in (alice, bob):
        call("PUT", f"/cart/items/{item}", {"qty": 1}, customer, status=204)

    failed_id = checkout(alice, "DECLINE", f"{TAG}-decline")
    failed = finished(alice, failed_id)
    assert failed["status"] == "CANCELLED"
    assert available(item) == {"productId": item, "available": 1, "reserved": 0}
    failed_payment = call("GET", f"/admin/orders/{failed_id}/payment", token=admin)
    assert failed_payment["status"] == "DECLINED"

    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
        first = pool.submit(checkout, alice, "DEMO", f"{TAG}-alice")
        duplicate = pool.submit(checkout, alice, "DEMO", f"{TAG}-alice")
        second = pool.submit(checkout, bob, "DEMO", f"{TAG}-bob")
        alice_id, duplicate_id, bob_id = first.result(), duplicate.result(), second.result()
    assert alice_id == duplicate_id
    alice_order, bob_order = finished(alice, alice_id), finished(bob, bob_id)
    assert {alice_order["status"], bob_order["status"]} == {"CONFIRMED", "CANCELLED"}
    assert available(item) == {"productId": item, "available": 0, "reserved": 0}
    call("POST", "/orders", {"address": ADDRESS, "paymentMode": "DECLINE"},
         alice, f"{TAG}-alice", status=409)
    call("GET", f"/orders/{alice_id}", token=bob, status=404)
    winner = alice_order if alice_order["status"] == "CONFIRMED" else bob_order
    assert winner["total"] == 99.50
    payment = call("GET", f"/admin/orders/{winner['orderId']}/payment", token=admin)
    assert payment["status"] == "PAID" and payment["amount"] == 99.50
    assert checkout(alice, "DEMO", f"{TAG}-alice") == alice_id
    call("PATCH", f"/admin/products/{item}", {**payload, "active": False}, admin)
    call("GET", f"/products/{item}", status=404)
    print("Passed registration, authorization, product management, decline and stock release, "
          "concurrent last-unit checkout, idempotency, price snapshots, and payment inspection.")


if __name__ == "__main__":
    main()
