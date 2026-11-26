# Linux + Java Log Analyzer

A small **Java** command-line tool that summarizes an application log, plus a set of
**Linux** exercises that answer the same questions with `grep`, `awk`, pipes, exit codes and cron.

The first ten minutes of most production incidents look like this: open the log, count the
errors, find when they started and which component throws them. This repo practices exactly that,
by hand on the command line and with a tool you wrote.

No frameworks, no dependencies: one Java file, run with `java` (JDK 17+).

> All log data is generated and invented.

## What the analyzer does

```bash
java src/LogAnalyzer.java logs/app.log --top 5 --max-errors 20
```

```
== Summary: logs/app.log
lines: 2044   analyzed: 2000   not in log format: 44
INFO: 1695   WARN: 190   ERROR: 115
first error: 08:06:18   last error: 18:00:00

== Errors per hour
13:00   11 ##########
14:00   43 ########################################
15:00   14 #############

== Errors per component
   49  PaymentService
   27  InventoryService

== Top 5 error messages
   42  PaymentService Payment gateway timeout after N ms for order N
   21  InventoryService Stock not found for SKU N

result: 115 errors, threshold 20 -> ALERT (exit 1)
```

- Groups similar errors by replacing numbers with `N` (order IDs, user IDs, milliseconds).
- `--since HH:MM` looks only at recent lines; `-` reads from a pipe.
- **Exit code** 0 = OK, 1 = more errors than `--max-errors`, 2 = bad arguments or file,
  so scripts and cron can act on it.

| Path | What it is |
|---|---|
| `src/LogAnalyzer.java` | The analyzer (one file, JDK only) |
| `scripts/generate_logs.sh` | Creates `logs/app.log` with a payment outage at 14:00; `--live` appends one line per second |
| `scripts/check_errors.sh` | The cron job: runs the analyzer, writes `logs/alerts.log` when the threshold is crossed |

## Setup

Any Linux or macOS terminal with Java 17+ (`java -version`). In the Multipass VM:

```bash
cd ~/logs-lab          # wherever you mounted or cloned the repo
chmod +x scripts/*.sh
bash scripts/generate_logs.sh
```

---

## Exercises

Do each one on the command line first, then compare with the analyzer.

### 1. Look before you search

```bash
ls -l scripts/                 # permissions: what does the x in -rwxr-xr-x mean?
wc -l logs/app.log             # how many lines?
head -5 logs/app.log           # format of a line
tail -5 logs/app.log           # the most recent lines
less logs/app.log              # scroll; /ERROR to search, n for next, q to quit
```

### 2. grep: find and count

```bash
grep -c ' ERROR ' logs/app.log                     # how many errors?
grep ' ERROR ' logs/app.log | head                 # what do they look like?
grep -i 'timeout' logs/app.log | wc -l             # case-insensitive
grep -v ' INFO ' logs/app.log | head               # everything that is NOT INFO
grep -A2 'NullPointerException' logs/app.log | head -9   # show the stack trace under each error
```

Why does the analyzer report 44 lines "not in log format"? (Hint: exercise 2, last command.)

### 3. Pipes: when did it start?

```bash
grep ' ERROR ' logs/app.log | cut -d' ' -f2 | cut -c1-2 | sort | uniq -c
```

Read it left to right: errors → the time column → the hour → sort → count each hour.
Compare with `== Errors per hour` from the analyzer. They must match.

### 4. awk: which component?

```bash
grep ' ERROR ' logs/app.log | awk '{print $4}' | sort | uniq -c | sort -rn
```

`awk '{print $4}'` prints the 4th space-separated field, `[PaymentService]`.
`sort -rn` sorts numbers, biggest first.

### 5. The analyzer

```bash
java src/LogAnalyzer.java logs/app.log
java src/LogAnalyzer.java logs/app.log --since 15:00         # did it recover after the outage?
grep PaymentService logs/app.log | java src/LogAnalyzer.java -   # combine with a pipe
```

### 6. Exit codes: how scripts make decisions

```bash
java src/LogAnalyzer.java logs/app.log --max-errors 20 > /dev/null; echo "exit code: $?"
java src/LogAnalyzer.java logs/app.log --max-errors 500 > /dev/null; echo "exit code: $?"
java src/LogAnalyzer.java missing.log; echo "exit code: $?"

java src/LogAnalyzer.java logs/app.log --max-errors 20 > /dev/null && echo "all good" || echo "page the on-call"
```

`$?` is the exit code of the last command. `&&` runs only on 0, `||` only on non-zero.
This is the same contract a scheduler (cron, Control-M, Workload Automation) uses.

### 7. Watch a log live

Terminal 1:
```bash
bash scripts/generate_logs.sh --live
```
Terminal 2:
```bash
tail -f logs/app.log                                   # every new line as it arrives
tail -f logs/app.log | grep --line-buffered ' ERROR '  # only errors, live
```
Stop with Ctrl+C. Then regenerate a clean log: `bash scripts/generate_logs.sh`.

### 8. Processes: background, find, stop

```bash
bash scripts/generate_logs.sh --live > /dev/null &    # & = run in the background
jobs                                                  # what is running from this shell
ps aux | grep '[g]enerate_logs'                       # find it system-wide (the [g] hides grep itself)
kill %1                                               # stop job 1 (or: kill <PID>)
```

### 9. Compile and package like a real tool

```bash
javac -d out src/LogAnalyzer.java                     # .java -> .class
jar --create --file log-analyzer.jar --main-class LogAnalyzer -C out .
java -jar log-analyzer.jar logs/app.log --top 3

mkdir -p ~/bin
printf '#!/usr/bin/env bash\nexec java -jar %s "$@"\n' "$PWD/log-analyzer.jar" > ~/bin/loganalyze
chmod +x ~/bin/loganalyze
~/bin/loganalyze logs/app.log --since 14:00 --top 3   # now it is a command
```

### 10. Schedule it with cron

```bash
crontab -e
# add this line (every minute), save and exit:
# * * * * * cd /home/ubuntu/logs-lab && bash scripts/check_errors.sh
```

Wait two minutes, then:

```bash
cat logs/checks.log            # one line per run: OK or ALERT
cat logs/alerts.log            # only the alerts
crontab -l                     # what is scheduled
crontab -r                     # remove it when done (removes ALL your cron jobs)
```

---

## What this practices

- Reading logs: `head`, `tail`, `tail -f`, `less`, `wc`
- Searching and counting: `grep` (`-c -i -v -A`), `cut`, `sort`, `uniq -c`, `awk`
- Pipes, redirection (`>`, `>>`, `/dev/null`) and exit codes (`$?`, `&&`, `||`)
- Permissions (`chmod +x`), background jobs, `ps`, `kill`
- Scheduling with cron
- Java: regular expressions, collections, CLI arguments, exit codes, compiling to a jar
