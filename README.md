# Takumi

Takumi is a website for planning a PC build. You pick parts, it tells you if they work together, and it compares prices from four stores. It was our capstone project in Information Systems at UT Arlington, Fall 2026, with a team of five.

![Takumi home page](images/home.png)

## Features

- Checks socket, memory type, power, case size, clearance and bottlenecks. You can't check out with parts that don't fit.
- Guided build for beginners, or pick parts in any order
- 124 parts with three store listings each
- Prebuilt PCs you can compare side by side
- Accounts, saved builds and a community showcase

The prices are samples, not live store data.

![Prebuilt PCs](images/prebuilts.png)

## Built with

- HTML, CSS and JavaScript
- Java 21 with its built-in web server
- PostgreSQL 16 ([database diagram](images/database.png))
- 76 automated tests

## Running it

You need Java 21 and Maven.

```
./start.sh
```

Open http://localhost:8080 and sign in with `demo@takumi.test` and `takumi-demo`.

To use PostgreSQL, run `./setup-db.sh` once, then `./start.sh db`. There's more in [DEVELOPER-NOTES.md](DEVELOPER-NOTES.md).

## My part

I worked on all of it, mostly structure and keeping the team coordinated, and I presented the code at the end. I used Claude for help with the Java server, the tests and the documentation.

Our professor suggested live prices instead of a fixed list. We added a price feed that updates the listings on a schedule and saves each change.
