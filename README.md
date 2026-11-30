# Grocery Store Management System
Java OOP project for module Object-Oriented Programming in Java, Vietnamese-German University, WS 2026.

A grocery store system for three kinds of users: customers who search for products and place orders, managers who control products, stock, orders and sales reports, and deliverymen who carry out deliveries.

**Online demo** [Open the live Grocery Store website on Railway](https://secure-perception-production.up.railway.app/)

**Run locally from ZIP** [Windows setup instructions](docs/RUN-ON-WINDOWS.md).

## Features

- **Customer:** register and log in, search and view products, manage a shopping cart, place an order, track order status
- **Manager:** add, update and delete products and categories, monitor stock levels, expiration dates and restock dates, view orders and transactions, generate sales reports
- **Deliveryman:** log in, view orders, start a delivery (BEING_DELIVERED) and complete it (DELIVERED)

## Repository layout

```
.
├── docs/        setup instructions and architecture diagram
├── database/    original group schema.sql and seed.sql
├── src/         Java code and runtime files for the full application
├── web/         original group web prototype
└── tests/       automated browser checks
```


## Demo accounts

All demo accounts use the password `Password123!`. They exist only in the sample data.

| Role | Username |
|---|---|
| Customer | `jamie`, `riley` |
| Manager | `manager1` |
| Deliveryman | `delivery1` |

## Documentation

See [Run on Windows](docs/RUN-ON-WINDOWS.md) and the [architecture diagram](docs/ARCHITECTURE.md). The Java application starts in [Main.java](src/grocerystore/Main.java) and uses the web and SQL files in `src/runtime/`.
