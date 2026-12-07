#!/usr/bin/env python3
"""Exercise the isolated local shop API without printing credentials or tokens."""

import json
import secrets
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path


BASE = "http://127.0.0.1:48080"
SHOP_ID = 1
CREDS = Path(__file__).with_name(".env.test")


def fail(message):
    raise RuntimeError(message)


def request(path, *, method="GET", payload=None, token=None):
    data = json.dumps(payload).encode() if payload is not None else None
    headers = {"tenant-id": "1", "Accept": "application/json"}
    if data is not None:
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=12) as response:
            body = response.read()
    except urllib.error.HTTPError as error:
        body = error.read()
        fail(f"{method} {path.split('?')[0]}: HTTP {error.code}: {body[:300].decode(errors='replace')}")
    except urllib.error.URLError as error:
        fail(f"{method} {path.split('?')[0]}: backend unavailable ({error.reason})")
    try:
        result = json.loads(body)
    except (ValueError, UnicodeDecodeError):
        fail(f"{method} {path.split('?')[0]}: non-JSON response")
    if result.get("code") != 0:
        fail(f"{method} {path.split('?')[0]}: code={result.get('code')} msg={result.get('msg')}")
    return result.get("data")


def main():
    if len(sys.argv) > 2 or (len(sys.argv) == 2 and sys.argv[1] != "--read-only"):
        fail("Usage: python3 infra/dev/smoke-api.py [--read-only]")
    if not CREDS.is_file():
        fail("Missing infra/dev/.env.test; seed the local test shop first")
    credentials = dict(line.split("=", 1) for line in CREDS.read_text().splitlines() if "=" in line)
    for key in ("SOMTOP_TEST_ADMIN_USERNAME", "SOMTOP_TEST_ADMIN_PASSWORD",
                "SOMTOP_TEST_MEMBER_MOBILE", "SOMTOP_TEST_MEMBER_PASSWORD"):
        if not credentials.get(key):
            fail(f"Missing local test credential key: {key}")

    admin = request("/admin-api/system/auth/login", method="POST", payload={
        "username": credentials["SOMTOP_TEST_ADMIN_USERNAME"],
        "password": credentials["SOMTOP_TEST_ADMIN_PASSWORD"],
    })
    if not isinstance(admin, dict) or admin.get("userId") != 127 or not admin.get("accessToken"):
        fail("Admin login did not return seeded user 127 and an access token")
    print("admin login OK (seeded user 127)")

    member = request("/app-api/member/auth/login", method="POST", payload={
        "mobile": credentials["SOMTOP_TEST_MEMBER_MOBILE"],
        "password": credentials["SOMTOP_TEST_MEMBER_PASSWORD"],
    })
    if not isinstance(member, dict) or member.get("userId") != 13 or not member.get("accessToken"):
        fail("Member login did not return seeded user 13 and an access token")
    print("member password login OK (seeded user 13)")

    token = admin["accessToken"]
    list_path = "/admin-api/bar/table/manage-list?" + urllib.parse.urlencode({"shopId": SHOP_ID})
    tables = request(list_path, token=token)
    if not isinstance(tables, list) or not any(t.get("tableCode") == "T1" and len(t.get("seats", [])) == 9 for t in tables):
        fail("Shop 1 does not expose seeded table T1 with nine seats")
    print("shop 1 table and nine seats read OK")

    if len(sys.argv) == 2:
        print("read-only API smoke OK")
        return

    code = "SMK" + secrets.token_hex(5).upper()
    table_id = None
    try:
        table_id = request("/admin-api/bar/table/manage/upsert", method="POST", token=token,
                           payload={"shopId": SHOP_ID, "tableCode": code, "name": "Local Smoke Table",
                                    "seatCount": 1, "status": 0})
        if not isinstance(table_id, int) or table_id <= 0:
            fail("Temporary table creation did not return a table ID")
        tables = request(list_path, token=token)
        if not any(t.get("id") == table_id and t.get("tableCode") == code and len(t.get("seats", [])) == 1
                   for t in tables):
            fail("Temporary table was not visible in shop 1")
        print("temporary table create/read OK")
    finally:
        if isinstance(table_id, int) and table_id > 0:
            delete_path = "/admin-api/bar/table/manage/delete?" + urllib.parse.urlencode(
                {"shopId": SHOP_ID, "tableId": table_id})
            request(delete_path, method="DELETE", token=token)
            print("temporary table cleaned up")
            if any(t.get("id") == table_id for t in request(list_path, token=token)):
                fail("Temporary table is still visible after cleanup")
    print("local API smoke OK")


if __name__ == "__main__":
    try:
        main()
    except RuntimeError as exc:
        print(f"API smoke failed: {exc}", file=sys.stderr)
        sys.exit(1)
