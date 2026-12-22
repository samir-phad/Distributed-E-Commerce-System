# OrderFlow API

Use `http://localhost:8080`. Private routes take `Authorization: Bearer <token>`. Signup always creates a customer.

| Method | Path | Input |
|---|---|---|
| POST | /api/auth/register | name, email, password |
| POST | /api/auth/login | email, password |
| GET | /api/products | q, category, sort, page |
| GET | /api/products/categories | |
| GET | /api/products/stock | |
| GET | /api/products/{id} | |
| GET | /api/cart | |
| PUT | /api/cart/items/{id} | qty, 0 to remove |
| POST | /api/orders | Checkout payload and Idempotency-Key header |
| GET | /api/orders | |
| GET | /api/orders/{id} | Owner or admin |
| GET, POST | /api/admin/products | POST accepts sku, name, category, description, price, active |
| PATCH | /api/admin/products/{id} | Full set of editable product fields |
| POST | /api/admin/stock/{id}/adjust | delta, reason |
| GET | /api/admin/orders | Optional status |
| GET | /api/admin/orders/{id}/payment | |

### Checkout example

```http
POST /api/orders
Authorization: Bearer <customer-token>
Content-Type: application/json
Idempotency-Key: demo-checkout-1

{
  "address": {"name":"Demo Customer","street":"1 Demo Street","city":"Pune","pin":"411001"},
  "paymentMode":"DEMO"
}
```

The server returns `202 Accepted` with an order ID, status, address, total, and item snapshots. Poll the order detail until it displays CONFIRMED or CANCELLED. Use DECLINE to simulate a declined charge. Reuse the same key to retry a checkout request whose result is unknown. A different payload with the same key returns 409. Use a new key when intentionally placing a new order after a cancellation.

Internal service endpoints require the `X-OrderFlow-Service` credential. They include product lookup, reservation create/commit/release, and payment charge/status/refund.

### Exercise recovery locally -

With the stack running, use `docker compose stop payment` and submit a successful demo checkout for an in-stock item. The order should reach PAYMENT_PENDING and the inventory reservation should remain. Run `docker compose restart order` and `docker compose start payment`. Refresh the order detail and allow time for the next retry. The existing order should become CONFIRMED and show one recorded payment. The worker may wait for an outstanding lease to expire after a restart.

Import [OrderFlow.postman_collection.json](OrderFlow.postman_collection.json) into Postman to try the customer and admin APIs. The collection saves the sign-in token and the last checkout order ID as collection variables.
