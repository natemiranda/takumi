# Takumi: a PC-building website that checks your parts

Takumi helps people build a computer. It checks that the parts work together, warns about weak pairings, compares prices across four stores, and takes a build through cart and checkout. It was the capstone project of a five-person team in Information Systems at UT Arlington, Fall 2026.

![Takumi home page](images/home.png)

## What it does

- **Compatibility checks:** seven rules cover the socket, memory type, power, case size, clearance and performance bottlenecks. A serious problem blocks checkout.
- **Two ways to build:** a guided, step-by-step path for beginners and a free one for experienced builders.
- **Prices:** 124 parts with three store listings each, and a price history that updates from a price feed. The prices are samples, not live store data.
- **More:** prebuilt PCs with side-by-side comparison, accounts, saved builds and a community showcase.

![Prebuilt PCs](images/prebuilts.png)

## How it is built

| Part | Technology |
| --- | --- |
| Website | HTML, CSS and JavaScript |
| Server | Java 21 using Java's built-in web server |
| Database | PostgreSQL 16 ([diagram](images/database.png)) |
| Tests | 76 automated tests, including 140 recorded scenarios that compare the Java server with the original prototype |

## Run it

You need Java 21 and Maven.

```
./start.sh
```

Then open http://localhost:8080. The demo login is `demo@takumi.test` with the password `takumi-demo`. To use PostgreSQL, run `./setup-db.sh` once, then `./start.sh db`. More detail is in [DEVELOPER-NOTES.md](DEVELOPER-NOTES.md).

## My part

I worked across the whole project, mostly on structure and coordination, and I presented the code in our final presentation. I used Claude, an AI assistant, for help with the Java server, its tests and the documentation.

## What changed after feedback

Our professor's one suggestion was live prices instead of a fixed list. We added a price feed that updates the listings on a schedule and records every change.
