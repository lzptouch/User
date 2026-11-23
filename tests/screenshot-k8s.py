#!/usr/bin/env python3
# 截取前端各页面截图（需先 port-forward 前端到 :8088，输出到 docs/screenshots/）
# 用法：python3 tests/screenshot-k8s.py [BASE=http://localhost:8088] [OUT=docs/screenshots]
import subprocess
import sys
import time

from playwright.sync_api import sync_playwright

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8088"
OUT = sys.argv[2] if len(sys.argv) > 2 else "docs/screenshots"


def redis_get(key):
    return subprocess.run(
        ["kubectl", "exec", "-n", "user", "deploy/redis", "--", "redis-cli", "GET", key],
        capture_output=True, text=True, timeout=15).stdout.strip()


def main():
    cap = {}
    with sync_playwright() as p:
        b = p.chromium.launch(headless=True)
        page = b.new_page(viewport={"width": 1440, "height": 900})
        page.on("response", lambda r: cap.update(uuid=r.json()["data"]["uuid"])
                if "/api/auth/captcha" in r.url else None)

        page.goto(f"{BASE}/login", wait_until="networkidle")
        page.wait_for_timeout(500)
        page.screenshot(path=f"{OUT}/01-login.png")

        page.fill('input[placeholder="用户名"]', "admin")
        page.fill('input[placeholder="密码"]', "Admin@123")
        page.fill('input[placeholder="验证码"]', redis_get(f"captcha:{cap['uuid']}"))
        page.click('button:has-text("登 录")')
        page.wait_for_url("**/dashboard", timeout=10000)
        page.wait_for_timeout(1000)
        page.screenshot(path=f"{OUT}/02-dashboard.png")

        page.click('.el-menu-item:has-text("用户管理")')
        page.wait_for_selector(".el-table__row", timeout=10000)
        page.wait_for_timeout(600)
        page.screenshot(path=f"{OUT}/03-users.png")

        page.click('.el-menu-item:has-text("角色权限")')
        page.wait_for_timeout(1200)
        page.screenshot(path=f"{OUT}/04-roles.png")

        b.close()
    print("done")


if __name__ == "__main__":
    main()
