#!/bin/sh
# Drag this file into a terminal and press Enter: it runs npm run build and npm run dev
# inside lens-web, wherever the terminal is. Press Ctrl+C to stop (Ctrl+Z only pauses it).
set -e
cd "$(dirname "$0")"
port="${PORT:-4173}"

# Only one server can use the port, so stop an old Lens preview that is still running.
for pid in $(lsof -nP -t -iTCP:"$port" -sTCP:LISTEN 2>/dev/null); do
    if ps -o command= -p "$pid" | grep -q "scripts/serve.mjs"; then
        echo "Stopping the old Lens preview that is still running (process $pid)"
        group=$(ps -o pgid= -p "$pid" | tr -d ' ')
        kill -TERM "$pid" 2>/dev/null || true
        # Ctrl+Z pauses the whole old run (server, npm and maybe this script), and a paused
        # program cannot stop. Resume them all so that they finish.
        kill -CONT "$pid" 2>/dev/null || true
        if [ "${group:-0}" -gt 1 ]; then kill -CONT -"$group" 2>/dev/null || true; fi
        sleep 1
    fi
done

npm run build
npm run dev
