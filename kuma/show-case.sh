#!/usr/bin/env bash
# Shows one official KUMA Case's terminal output, then its Judge report, so each can be screenshotted.
# Usage (from the repo root):  bash kuma/show-case.sh 05
# Screen 1 = caseNN-terminal.png, screen 2 = caseNN-judge.png  (Cmd+Shift+4, then Space, then click the window).
set -euo pipefail
R=evidence/kuma/results
case "$1" in
  01) RUN=run_a50d07bb4c644f10a0b85ef83c541eed ;; 02) RUN=run_129e4ec2c8cf400791daf733b29ff244 ;;
  03) RUN=run_2d71c46532c644eaaf3ca07509d844d9 ;; 04) RUN=run_96fc17494638486b89ddd9eba6b6d90a ;;
  05) RUN=run_8e6d698052034930a9846c891b31b687 ;; 06) RUN=run_18250d4efcc544efb48ee6e135400405 ;;
  07) RUN=run_fa94c6f53fdf4b1a8ae8027fe58fb066 ;; 08) RUN=run_56aa95dede95488e8fb654aa20a8c819 ;;
  09) RUN=run_f67113b6f68d4b08bf5a87b0cf8bf722 ;; 10) RUN=run_f0c87d7744854a5c979004eac9360991 ;;
  *) echo "usage: bash kuma/show-case.sh 01..10"; exit 1 ;;
esac
if [ ! -f "$R/official-run-$1-console.txt" ]; then
  echo "No saved console output for Case $1 (Cases 01-04 already have screenshots in evidence/kuma/screenshots)."; exit 0
fi
clear
echo "=== Case $1 · official KUMA run · $R/official-run-$1-console.txt ==="
cat "$R/official-run-$1-console.txt"
read -r -p $'\n[screenshot now as case'"$1"$'-terminal.png, then press Enter] ' _
clear
echo "$R/$RUN.json"
python3 -m json.tool "$R/$RUN.json" | head -60
read -r -p $'\n[screenshot now as case'"$1"$'-judge.png, then press Enter] ' _
clear
