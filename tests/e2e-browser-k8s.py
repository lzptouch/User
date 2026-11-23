#!/usr/bin/env python3
# K8s 部署后的浏览器端 E2E：模拟真实用户输入与点击
# 覆盖：登录页渲染 → 验证码(从 K8s 内 Redis 取码) → admin 登录 → dashboard
#       → 用户管理列表(前端经 nginx→网关→iam 全链路) → 错误密码提示 → 退出登录
# 用法：python3 tests/e2e-browser-k8s.py [BASE=http://localhost:8088]
# 依赖：playwright + chromium（本机可用 agent 项目 .venv-e2e 的解释器）
import json
import subprocess
import sys
import time

from playwright.sync_api import sync_playwright

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8088"
NS = "user"
PASS = 0
FAIL = 0
api_calls = []  # 记录前端发出的 /api 请求（验证前端→后端链路）


def ok(name):
    global PASS
    PASS += 1
    print(f"PASS  {name}")


def bad(name, expect, got):
    global FAIL
    FAIL += 1
    print(f"FAIL  {name} (expect={expect} got={got})")


def chk(name, expect, got):
    ok(name) if expect == got else bad(name, expect, got)


def redis_get(key):
    r = subprocess.run(
        ["kubectl", "exec", "-n", NS, "deploy/redis", "--", "redis-cli", "GET", key],
        capture_output=True, text=True, timeout=15)
    return r.stdout.strip()


def main():
    captcha = {"uuid": None}

    def on_response(resp):
        if "/api/" in resp.url:
            try:
                api_calls.append((resp.url, resp.status))
            except Exception:
                pass
        if "/api/auth/captcha" in resp.url:
            try:
                d = resp.json()
                captcha["uuid"] = (d.get("data") or {}).get("uuid")
            except Exception:
                pass

    def fresh_captcha_code(page):
        captcha["uuid"] = None
        page.click('img[alt="验证码"]')
        for _ in range(50):
            if captcha["uuid"]:
                break
            time.sleep(0.1)
        code = redis_get(f"captcha:{captcha['uuid']}")
        return code

    # 重置 Redis：清空登录失败计数（防 admin 被锁）与历史验证码
    subprocess.run(["kubectl", "exec", "-n", NS, "deploy/redis", "--", "redis-cli", "FLUSHDB"],
                   capture_output=True, timeout=15)

    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        page = browser.new_page()
        page.on("response", on_response)
        page.on("console", lambda m: print(f"  [console.{m.type}] {m.text}") if m.type == "error" else None)

        # B1 登录页渲染 + 验证码接口被前端调用（前端→nginx→网关→iam）
        page.goto(f"{BASE}/login", wait_until="networkidle")
        chk("B1 登录页标题", "用户中心", page.text_content("h2").strip())
        chk("B1 验证码图片已加载", True, page.is_visible('img[alt="验证码"]'))
        chk("B1 验证码 uuid 已获取", True, captcha["uuid"] is not None)

        # B2 错误密码登录 → 后端 401/code=10002，停留登录页
        # （前端按设计对 10002 不弹 ElMessage、不触发续签，见 utils/request.js）
        code = redis_get(f"captcha:{captcha['uuid']}")
        page.fill('input[placeholder="用户名"]', "admin")
        page.fill('input[placeholder="密码"]', "wrong-password")
        page.fill('input[placeholder="验证码"]', code)
        with page.expect_response(lambda r: "/api/auth/login" in r.url, timeout=15000) as ri:
            page.click('button:has-text("登 录")')
        chk("B2 错误密码→HTTP 401", 401, ri.value.status)
        chk("B2 停留登录页", True, "/login" in page.url)
        # 登录失败后页面会自动刷新验证码（login/index.vue catch），等它完成避免竞态
        with page.expect_response(lambda r: "/api/auth/captcha" in r.url, timeout=15000) as ci:
            pass
        captcha["uuid"] = ci.value.json()["data"]["uuid"]

        # B3 正确登录 → 跳转 dashboard
        code = redis_get(f"captcha:{captcha['uuid']}")
        page.fill('input[placeholder="用户名"]', "admin")
        page.fill('input[placeholder="密码"]', "Admin@123")
        page.fill('input[placeholder="验证码"]', code)
        with page.expect_response(lambda r: "/api/auth/login" in r.url, timeout=15000) as ri2:
            page.click('button:has-text("登 录")')
        chk("B3 登录接口 200", 200, ri2.value.status)
        try:
            page.wait_for_url("**/dashboard", timeout=10000)
            ok("B3 登录成功跳转 /dashboard")
        except Exception:
            bad("B3 登录成功跳转 /dashboard", "/dashboard", page.url)
        # 顶栏显示昵称或用户名（admin 的昵称是"系统管理员"）
        header_text = (page.text_content(".el-header .el-dropdown") or "").strip()
        chk("B3 顶栏显示当前用户", True, len(header_text) > 0)

        # B4 用户管理页：菜单点击 → 表格加载（验证动态菜单 + 列表接口）
        page.click('.el-menu-item:has-text("用户管理")')
        page.wait_for_selector(".el-table__row", timeout=10000)
        rows = page.locator(".el-table__row").count()
        chk("B4 用户列表有数据", True, rows > 0)
        users_api = [c for c in api_calls if "/api/users/page" in c[0]]
        chk("B4 列表接口 200", True, any(s == 200 for _, s in users_api))

        # B5 全链路：前端所有 /api 请求均为同源（经 nginx 反代到 K8s 网关）
        non_same_origin = [u for u, _ in api_calls if not u.startswith(BASE)]
        chk("B5 /api 请求全部同源(经 nginx 反代)", 0, len(non_same_origin))
        chk("B5 后端 API 调用次数>0", True, len(api_calls) > 0)

        # B6 退出登录 → 回到 /login
        page.click(".el-header .el-dropdown span")
        page.click('.el-dropdown-menu__item:has-text("退出登录")')
        try:
            page.wait_for_url("**/login**", timeout=8000)
            ok("B6 退出登录回到 /login")
        except Exception:
            bad("B6 退出登录回到 /login", "/login", page.url)

        browser.close()

    print(f"\n结果：PASS={PASS} FAIL={FAIL}")
    sys.exit(0 if FAIL == 0 else 1)


if __name__ == "__main__":
    main()
