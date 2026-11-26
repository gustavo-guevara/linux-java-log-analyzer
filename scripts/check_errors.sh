#!/usr/bin/env bash
# What cron runs: analyze the log, and if there are too many errors, write an alert.
#   bash scripts/check_errors.sh                 threshold 20 errors
#   MAX_ERRORS=100 bash scripts/check_errors.sh
# Exit code is the analyzer's: 0 OK, 1 ALERT, 2 problem running the check.
cd "$(dirname "$0")/.."
MAX_ERRORS="${MAX_ERRORS:-20}"

java src/LogAnalyzer.java logs/app.log --max-errors "$MAX_ERRORS" > logs/last_report.txt 2>&1
RC=$?

case $RC in
  0) echo "$(date '+%F %T') OK    $(grep -m1 '^INFO:' logs/last_report.txt)" >> logs/checks.log ;;
  1) echo "$(date '+%F %T') ALERT $(grep -m1 '^result:' logs/last_report.txt)" | tee -a logs/alerts.log >> logs/checks.log ;;
  *) echo "$(date '+%F %T') FAIL  analyzer exit $RC: $(head -1 logs/last_report.txt)" | tee -a logs/alerts.log >> logs/checks.log ;;
esac
exit $RC
