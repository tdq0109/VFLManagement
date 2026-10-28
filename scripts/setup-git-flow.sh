#!/usr/bin/env bash
# Tạo nhánh làm việc theo git flow của nhóm (Git Bash trên Windows cũng chạy được):
#   ./scripts/setup-git-flow.sh CHK-01 ma-qr-vao-cua
set -euo pipefail

if [ $# -lt 2 ]; then
  echo "Cách dùng: $0 <mã-SRS> <mô-tả-không-dấu>   vd: $0 CHK-01 ma-qr-vao-cua"
  exit 1
fi

git fetch origin
git checkout develop
git pull --ff-only origin develop
git checkout -b "feature/$1-$2"
echo "Đã tạo nhánh feature/$1-$2 từ develop. Commit theo Conventional Commits, rồi mở Pull Request vào develop."
