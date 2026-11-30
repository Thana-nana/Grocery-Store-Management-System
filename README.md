# Grocery Store Management System
Java OOP project for module Object-Oriented Programming in Java, Vietnamese-German University, WS 2026.

A grocery store system for three kinds of users: customers who search for products and place orders, managers who control products, stock, orders and sales reports, and deliverymen who carry out deliveries.

**Online demo** [Open the live Grocery Store website on Railway](https://secure-perception-production.up.railway.app/)

**Run locally from ZIP** [Windows setup instructions](#run-locally-on-windows).

## Features

- **Customer:** register and log in, search and view products, manage a shopping cart, place an order, track order status
- **Manager:** add, update and delete products and categories, monitor stock levels, expiration dates and restock dates, view orders and transactions, generate sales reports
- **Deliveryman:** log in, view orders, start a delivery (BEING_DELIVERED) and complete it (DELIVERED)

## Repository layout

```
.
├── database/    original group schema.sql and seed.sql
├── src/         Java code and runtime files for the full application
└── web/         original group web prototype
```


## Demo accounts

All demo accounts use the password `Password123!`. They exist only in the sample data.

| Role | Username |
|---|---|
| Customer | `jamie`, `riley` |
| Manager | `manager1` |
| Deliveryman | `delivery1` |

## Run locally on Windows

### Prerequisites

- Install JDK 17 and make sure `java` and `javac` are available in PowerShell.
- Start MySQL on port 3306. Use a local MySQL account with permission to create the demo database, tables, and triggers.

### Start the application

1. Download and extract this repository as a ZIP.
2. Open PowerShell in the extracted folder and run:

   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File .\Start-GroceryStore.ps1
   ```

3. Enter your **local MySQL** username and password. The script compiles the Java code, prepares the `grocery_store_demo` database and starts the server.
4. Open [http://127.0.0.1:8080/](http://127.0.0.1:8080/). Press **Ctrl+C** in PowerShell to stop the server.

The ZIP includes the Java source, JDBC libraries and web files needed to run locally.

### Files used by the application

- `src/grocerystore/controller/` contains the Java HTTP controllers and session management.
- `src/grocerystore/Main.java` is the Java entry point.
- `src/runtime/grocerystore-web-main/` is the web interface connected to the Java backend.
- `src/runtime/database/schema.sql` defines the schema initialized by the script.
- `src/runtime/database/seed.sql` is optional sample data. To load the sample catalog, select `grocery_store_demo` in MySQL Workbench and run this seed file after starting the application. Demo orders require the matching demo accounts to exist.

The original group prototype and SQL files remain in `web/` and `database/`.
