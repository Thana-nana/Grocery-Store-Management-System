# Run the Grocery Store on Windows

## Prerequisites

- Install JDK 17 and make sure `java` and `javac` are available in PowerShell.
- Start MySQL on port 3306. Use a local MySQL account with permission to create the demo database, tables, and triggers.

## Start the application

1. Download and extract this repository as a ZIP.
2. Open PowerShell in the extracted folder and run:

   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File .\Start-GroceryStore.ps1
   ```

3. Enter your **local MySQL** username and password. The script compiles the Java code, prepares the `grocery_store_demo` database and starts the server.
4. Open [http://127.0.0.1:8080/](http://127.0.0.1:8080/). Press **Ctrl+C** in PowerShell to stop the server.

The ZIP includes the Java source, JDBC libraries and web files used by the running application. Docker can also build the project from this repository without downloading application code from another repository.

## Files used by the application

- `src/grocerystore/controller/` contains the Java HTTP controllers and session management.
- `src/grocerystore/Main.java` is the Java entry point.
- `src/runtime/grocerystore-web-main/` is the web interface connected to the Java backend.
- `src/runtime/database/schema.sql` defines the schema initialized by the script.
- `src/runtime/database/seed.sql` is optional sample data. To load the sample catalog, select `grocery_store_demo` in MySQL Workbench and run this seed file after starting the application. Demo orders require the matching demo accounts to exist.

The original group prototype and SQL files remain in `web/` and `database/`.
