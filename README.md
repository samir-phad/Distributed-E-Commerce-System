# OrderFlow

OrderFlow is a distributed demo store built with **React and Vite**, **Java 21 and Spring Boot**, and **MySQL 8.4**. Customers can register, browse products, manage a server-side cart, simulate checkout, and track their orders. Administrators can manage products, make audited stock adjustments, and inspect payments.

## Run on Windows with Docker Desktop

1. Install Docker Desktop and start its engine.
2. Extract the ZIP and open the `OrderFlow` folder in PowerShell or in IntelliJ IDEA.
3. Run:

   ```powershell
   docker compose up --build
   ```

4. Open [http://localhost:8080](http://localhost:8080). First startup downloads images, builds React and Java, and runs Flyway migrations. If the page appears before the services finish starting, check `docker compose logs identity catalog inventory order payment` and refresh.
5. Register a customer or sign in as the demo administrator using `admin@orderflow.test` and `OrderFlowDemo123!`.

Docker Compose exposes only the gateway, on the local loopback interface. The demo uses simulated payments and seeded prices in INR. Set custom local credentials in a `.env` file if needed. Use letters, digits, underscores or hyphens for `ORDERFLOW_DB_PASSWORD` because MySQL's initialization script appends service names to it. Set it before the first database startup. Use `ORDERFLOW_ADMIN_EMAIL`, `ORDERFLOW_ADMIN_PASSWORD`, and `ORDERFLOW_INTERNAL_TOKEN` to override the other defaults. The admin initializer creates the configured email if absent. It does not reset passwords on existing users.

Stop the stack with `docker compose down`. The database and signing keys persist across stops. Use `docker compose logs -f order inventory payment` to follow checkout processing.

## Try the customer and admin flows

- Register, add a product to your cart, and check out using a sample Indian delivery address.
- Select **Simulate payment decline**. The order should show **CANCELLED**, its reservation should be released, and the cart should still be available.
- Return to the cart and place a new order with **Simulate payment success**. The order detail should progress to **CONFIRMED** and offer a printable receipt.
- Sign in as admin, open **Products** to create or deactivate products, then use **Inventory** to set available stock. Use **Orders** to filter by status and inspect a recorded payment.

## Architecture

| Component | Port on the Compose network | Owns |
|---|---:|---|
| React and Nginx gateway | 8080 | Storefront, admin console, routing |
| Identity | 8081 | Accounts, BCrypt password hashes, RSA-signed JWTs |
| Catalog | 8082 | Products and authoritative prices |
| Order | 8083 | Carts, immutable order items and saga progress |
| Inventory | 8084 | Stock, reservations and adjustment audit |
| Payment | 8085 | Simulated charges and refunds |

The five backend processes use one Maven project and one build artifact. Each starts with a single Spring profile and connects as its own MySQL user to its own schema. Flyway runs the migrations for that profile. Spring JDBC supplies explicit transaction boundaries and conditional stock updates. Nginx serves the compiled React app and routes browser APIs. The Spring services validate JWTs and authorize customer or admin access. Internal endpoint calls use a separate service credential and have no gateway route.

## How checkout works

1. The order service reads the server-side cart and gets prices from the catalog. It saves a PENDING order, price snapshots and a saga row in one transaction. A unique customer/key pair and a request hash protect retries. A cart revision also prevents duplicate active orders for the same cart.
2. The saga worker claims due work with a database lock and a lease. It commits the claim before making HTTP requests.
3. The inventory service reserves all products in one transaction. A conditional update checks availability and reserves stock in a consistent product order. Insufficient availability rolls back the whole reservation.
4. The payment service stores one charge per order. The worker retries the same operation after uncertain network failures, so a lost response does not create another charge.
5. Once payment is recorded, inventory commit is idempotent and the order becomes CONFIRMED. A definite decline moves through CANCEL_PENDING, releases stock and marks the order CANCELLED.
6. A restarted order process resumes outstanding jobs after the lease expires. A retry uses exponential backoff. If inventory commit cannot complete after a charge, the order stays pending and retries the commit. The demo exposes an internal idempotent refund operation but requires operator investigation for a permanent paid-order failure.

## Work on the code

- `frontend/src/` contains the React pages and API client. From `frontend`, run `npm ci` then `npm run dev` with Node 22. Vite proxies API requests to the running gateway at port 8080.
- Import `backend/pom.xml` as a Maven project in IntelliJ IDEA with JDK 21. Run `mvn package` in `backend` to build the JAR.
- `backend/src/main/resources/db/` contains one migration directory per backend service.
- Access tokens live in browser memory. Reloading asks you to sign in again. The server-side cart persists.

## Verify

Run `python tests/smoke.py` after startup. This test runs against the real gateway and MySQL, creates temporary demo records with unique names, and checks role enforcement, cart and catalog operations, payment decline and stock release, concurrent last-unit ordering, and checkout retries. It deactivates its test product after success.

The demo relies on local routing and simulated payments. The admin console displays the latest 100 orders. See [API.md](docs/API.md) for the API reference.
