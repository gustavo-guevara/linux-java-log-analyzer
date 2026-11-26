#!/usr/bin/env bash
# Create a sample application log to practice on. All data is invented.
#   bash scripts/generate_logs.sh            2000 lines for today, 08:00-18:00 -> logs/app.log
#   bash scripts/generate_logs.sh 5000       5000 lines
#   bash scripts/generate_logs.sh --live     append one line per second until Ctrl+C (try tail -f)
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p logs
LOG=logs/app.log

if [ "${1:-}" = "--live" ]; then
  echo "appending to $LOG every second, Ctrl+C to stop"
  comps=(OrderService PaymentService AuthService InventoryService NotificationService)
  while true; do
    c=${comps[$((RANDOM % 5))]}
    r=$((RANDOM % 100))
    if   [ $r -lt 10 ]; then lvl=ERROR msg="Request failed with status 500 for order $((RANDOM % 9000 + 1000))"
    elif [ $r -lt 25 ]; then lvl=WARN  msg="Slow response: $((RANDOM % 2000 + 1000)) ms"
    else                     lvl=INFO  msg="Request completed in $((RANDOM % 300 + 5)) ms"
    fi
    echo "$(date '+%F %T') $lvl [$c] $msg" | tee -a "$LOG"
    sleep 1
  done
fi

N="${1:-2000}"
DAY="$(date +%F)"
awk -v n="$N" -v day="$DAY" -v seed="$RANDOM" '
BEGIN {
  srand(seed)
  split("OrderService PaymentService AuthService InventoryService NotificationService", comp, " ")
  start = 8 * 3600; span = 10 * 3600
  for (i = 1; i <= n; i++) {
    t = start + int(i * span / n)
    h = int(t / 3600); m = int((t % 3600) / 60); s = t % 60
    ts = sprintf("%s %02d:%02d:%02d", day, h, m, s)
    incident = (h == 14 && m < 30)            # the payment outage everyone will ask about
    r = rand()
    if (incident && r < 0.45) {
      printf "%s ERROR [PaymentService] Payment gateway timeout after %d ms for order %d\n", ts, 3000, 1000 + int(rand() * 9000)
      continue
    }
    c = comp[1 + int(rand() * 5)]
    if (r < 0.03) {
      e = int(rand() * 4)
      if (e == 0) printf "%s ERROR [%s] Database connection refused (attempt %d of 3)\n", ts, c, 1 + int(rand() * 3)
      else if (e == 1) printf "%s ERROR [AuthService] Invalid token for user %d\n", ts, 100 + int(rand() * 900)
      else if (e == 2) printf "%s ERROR [InventoryService] Stock not found for SKU %d\n", ts, 10000 + int(rand() * 90000)
      else {
        printf "%s ERROR [%s] Unexpected error: java.lang.NullPointerException\n", ts, c
        printf "    at com.example.%s.handle(%s.java:%d)\n", c, c, 40 + int(rand() * 200)
        printf "    at com.example.Router.dispatch(Router.java:88)\n"
      }
    } else if (r < 0.12) {
      printf "%s WARN [%s] Slow response: %d ms\n", ts, c, 1000 + int(rand() * 2000)
    } else {
      printf "%s INFO [%s] Request completed in %d ms\n", ts, c, 5 + int(rand() * 300)
    }
  }
}' > "$LOG"
echo "generated $LOG: $(wc -l < "$LOG") lines for $DAY"
