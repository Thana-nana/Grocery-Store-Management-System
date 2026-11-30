# Three-tier architecture

```mermaid
flowchart LR
    UI["HTML, CSS, JavaScript"] -->|"HTTP / JSON via api.js"| Controller["Java controllers"]
    Controller -->|"DAO interfaces"| DAO["JDBC DAO implementations"]
    DAO -->|"SQL via JDBC"| MySQL[("MySQL")]
```

The application starts at `src/grocerystore/Main.java`. The controllers are in `src/grocerystore/controller/`, and the application web files, schema, and libraries are in `src/runtime/`. See [Run on Windows](RUN-ON-WINDOWS.md) for setup instructions.
