"""Run Task 24 acceptance checks against an isolated database and two local API processes."""
import base64
from concurrent.futures import ThreadPoolExecutor
import json
from html import escape
import os
from pathlib import Path
import secrets
import subprocess
import tempfile
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
from uuid import uuid4

ROOT = Path(__file__).resolve().parents[2]
JAVA = Path(os.environ["JAVA_HOME"]) / "bin" / "java.exe"
JAR = ROOT / "build/libs/test-ders-0.0.1-SNAPSHOT.jar"
DB = "task24_verify_" + uuid4().hex[:12]
ADMIN = "verify_admin"
PASSWORD = "CheckAa9-" + secrets.token_hex(12)
NEW_PASSWORD = "ChangedAa9-" + secrets.token_hex(12)
ADMIN_PASSWORD = "AdminAa9-" + secrets.token_hex(12)
TEST_KEY = base64.b64encode(secrets.token_bytes(32)).decode()
PROCESSES = []
LOGS = []
TOKENS = []
PASSED = set()
NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)


def docker(*args):
    result = subprocess.run(
        ["docker", "compose", "exec", "-T", "postgres", *args],
        cwd=ROOT, capture_output=True, text=True, check=True, creationflags=NO_WINDOW,
    )
    return result.stdout.strip()


def sql(statement):
    return docker("psql", "-U", "postgres", "-d", DB, "-v", "ON_ERROR_STOP=1", "-Atc", statement)


def request(port, method, path, expected, *, body=None, token=None, code=None, trace=False):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    req = Request(f"http://127.0.0.1:{port}/test-demo{path}", data, headers, method=method)
    try:
        response = urlopen(req, timeout=15)
    except HTTPError as error:
        response = error
    with response:
        status = response.status
        raw = response.read()
        result = json.loads(raw) if raw and "json" in response.headers.get("Content-Type", "") else raw
        allowed = expected if isinstance(expected, tuple) else (expected,)
        assert status in allowed, (method, path, status, result.get("code") if isinstance(result, dict) else None)
        if code:
            assert result["code"] == code, (path, result["code"], code)
        if trace:
            assert result["traceId"] and result["traceId"] == response.headers["X-Trace-Id"], path
        return result


def start(port, access_ttl="15m"):
    log = Path(tempfile.gettempdir()) / f"{DB}-{port}.log"
    LOGS.append(log)
    env = os.environ | {
        "JWT_SECRET": TEST_KEY, "JWT_ACCESS_TTL": access_ttl,
        "ADMIN_USERNAME": ADMIN, "ADMIN_EMAIL": "verify_admin@example.test",
        "ADMIN_PASSWORD": ADMIN_PASSWORD, "TOKEN_CLEANUP_CRON": "* * * * * *",
        "SPRING_DATASOURCE_URL": f"jdbc:postgresql://127.0.0.1:5432/{DB}",
        "SERVER_PORT": str(port), "SERVER_ADDRESS": "127.0.0.1",
        "LOGGING_FILE_NAME": str(log),
    }
    with log.with_suffix(".console.log").open("w", encoding="utf8") as output:
        proc = subprocess.Popen([str(JAVA), "-jar", str(JAR)], cwd=ROOT, env=env,
                                stdout=output, stderr=subprocess.STDOUT, creationflags=NO_WINDOW)
    PROCESSES.append(proc)
    for _ in range(80):
        if proc.poll() is not None:
            raise RuntimeError(f"API startup failed. See {log}")
        try:
            request(port, "GET", "/api/students", 401)
            return
        except URLError:
            time.sleep(0.25)
    raise RuntimeError(f"API did not become ready. See {log}")


def mark(number, result):
    assert number not in PASSED
    PASSED.add(number)
    print(f"{number:02d} PASS {result}", flush=True)


def payload(token):
    middle = token.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(middle + "=" * (-len(middle) % 4)))


def pair(port, login, password=PASSWORD):
    value = request(port, "POST", "/api/auth/login", 200, body={"login": login, "password": password})
    TOKENS.extend((value["accessToken"], value["refreshToken"]))
    return value


def rotate(port, refresh, expected=200, code=None):
    value = request(port, "POST", "/api/auth/refresh", expected, body={"refreshToken": refresh}, code=code)
    if "accessToken" in value:
        TOKENS.extend((value["accessToken"], value["refreshToken"]))
    return value


def write_logout_evidence(sid):
    issued = sql(f"""select jti, token_type, revoked, revoke_reason
                   from auth_tokens where session_id='{sid}' order by token_type""")
    denied = sql(f"""select b.jti, b.token_type, b.reason
                   from token_blacklist b join auth_tokens t using(jti)
                   where t.session_id='{sid}' order by b.token_type""")
    print(f"    PostgreSQL confirmed {len(issued.splitlines())} auth_tokens rows and "
          f"{len(denied.splitlines())} token_blacklist rows", flush=True)
    directory = os.environ.get("TASK24_EVIDENCE_DIR")
    if not directory:
        return

    def table(title, columns, data):
        headers = "".join(f"<th>{escape(col)}</th>" for col in columns)
        rows = "".join("<tr>" + "".join(f"<td>{escape(cell)}</td>" for cell in row.split("|")) + "</tr>"
                       for row in data.splitlines())
        return f"<h2>{title}</h2><table><thead><tr>{headers}</tr></thead><tbody>{rows}</tbody></table>"

    page = """<!doctype html><meta charset="utf-8"><title>Task 24 — Logout verification</title>
<style>body{font:16px system-ui;margin:40px;color:#192334;background:#f5f7fa}
main{display:block;width:100%;max-width:1040px;min-width:760px;box-sizing:border-box;margin:auto;background:white;padding:30px;border:1px solid #d5dde8}
h1{margin-top:0} h2{margin-top:28px} table{border-collapse:collapse;width:100%}
td,th{padding:10px;text-align:left;border-bottom:1px solid #d5dde8} th{background:#ebf1f8}
td:first-child{font-family:monospace}</style>
<main><h1>Task 24 · PostgreSQL after logout</h1>
<p>Synthetic account. POST /api/auth/logout returned 204. Reusing its access token returned 401 ERR-2704.</p>
<p>Rows below were read from the isolated PostgreSQL database by the acceptance check.</p>"""
    page += table("auth_tokens", ["jti", "token_type", "revoked", "revoke_reason"], issued)
    page += table("token_blacklist", ["jti", "token_type", "reason"], denied)
    page += "</main>"
    target = Path(directory)
    target.mkdir(parents=True, exist_ok=True)
    (target / "logout-postgres.html").write_text(page, encoding="utf8")


def register(port, name):
    data = {"username": name, "email": name + "@example.test", "password": PASSWORD, "role": "ADMIN"}
    value = request(port, "POST", "/api/auth/register", 201, body=data)
    assert value["role"] == "USER" and value["enabled"] and "password" not in value
    return value


def run(port):
    missing = request(port, "GET", "/api/students?lang=rus", 401, code="ERR-2700", trace=True)
    assert missing["message"] == "Требуется вход"
    mark(1, "missing token: localized 401 and trace ID")

    alice = register(port, "verify_alice")
    bob = register(port, "verify_bob")
    manager = register(port, "verify_manager")
    first = request(port, "POST", "/api/auth/login", 401, body={"login": "verify_alice", "password": NEW_PASSWORD},
                    code="ERR-2701", trace=True)
    second = request(port, "POST", "/api/auth/login", 401, body={"login": "verify_missing", "password": NEW_PASSWORD},
                     code="ERR-2701", trace=True)
    assert first["message"] == second["message"]
    assert sql("select count(*) from accounts where password like '$2%'") == "4"
    mark(2, "wrong password and unknown login return the same error")

    admin = pair(port, ADMIN, ADMIN_PASSWORD)
    bearer = admin["accessToken"]
    assert (admin["tokenType"], admin["accessExpiresIn"], admin["refreshExpiresIn"]) == ("Bearer", 900, 604800)
    access_claims, refresh_claims = map(payload, (bearer, admin["refreshToken"]))
    assert access_claims["sid"] == refresh_claims["sid"] and access_claims["jti"] != refresh_claims["jti"]
    sid = access_claims["sid"]
    assert sql(f"select count(*) from auth_tokens where session_id='{sid}'") == "2"
    mark(3, "login issues two persisted token identifiers under one session ID")

    request(port, "GET", "/api/students", 200, token=bearer)
    mark(4, "access JWT opens protected route, MDC log checked in scenario 14")
    request(port, "GET", "/api/students", 401, token=admin["refreshToken"], code="ERR-2705")
    mark(5, "refresh token is rejected as bearer authorization")

    session = pair(port, "verify_alice@example.test")
    logout_sid = payload(session["accessToken"])["sid"]
    request(port, "POST", "/api/auth/logout", 204, token=session["accessToken"])
    request(port, "GET", "/api/students", 401, token=session["accessToken"], code="ERR-2704")
    assert sql(f"select count(*) from auth_tokens where session_id='{logout_sid}' and revoked and revoke_reason='LOGOUT'") == "2"
    assert sql(f"""select count(*) from token_blacklist b join auth_tokens t using (jti)
                where t.session_id='{logout_sid}' and b.reason='LOGOUT'""") == "2"
    write_logout_evidence(logout_sid)
    mark(6, "logout revokes both rows and makes the old access token unusable")

    original = pair(port, "verify_alice")
    other = pair(port, "verify_alice")
    rotated = rotate(port, original["refreshToken"])
    assert payload(rotated["accessToken"])["sid"] == payload(original["accessToken"])["sid"]
    for key in ("accessToken", "refreshToken"):
        assert payload(rotated[key])["jti"] != payload(original[key])["jti"]
    request(port, "GET", "/api/students", 401, token=original["accessToken"], code="ERR-2704")
    rotate(port, original["refreshToken"], 401, "ERR-2706")
    for token in (rotated["accessToken"], other["accessToken"]):
        request(port, "GET", "/api/students", 401, token=token, code="ERR-2704")
    assert sql(f"select count(*) from auth_tokens where account_id={alice['id']} and not revoked") == "0"
    assert sql(f"""select count(*) from auth_tokens where account_id={alice['id']}
                 and revoke_reason='REFRESH_REUSE_DETECTED'""") == "4"
    mark(7, "refresh reuse returns 401 and commits revocation across sessions")

    a = pair(port, "verify_alice")
    b = pair(port, "verify_alice")
    sessions = request(port, "GET", "/api/auth/sessions", 200, token=a["accessToken"])
    assert len(sessions) == 2 and sum(entry["current"] for entry in sessions) == 1
    sid_b = payload(b["accessToken"])["sid"]
    bob_login = pair(port, "verify_bob")
    request(port, "DELETE", f"/api/auth/sessions/{sid_b}", 404, token=bob_login["accessToken"], code="ERR-2716")
    request(port, "DELETE", f"/api/auth/sessions/{sid_b}", 204, token=a["accessToken"])
    request(port, "GET", "/api/students", 401, token=b["accessToken"], code="ERR-2704")
    request(port, "GET", "/api/students", 200, token=a["accessToken"])
    mark(8, "two sessions, ownership check, and targeted session revocation")

    request(port, "DELETE", "/api/students/1", 403, token=a["accessToken"], code="ERR-2707", trace=True)
    mark(9, "USER gets 403 for a domain DELETE")

    request(port, "PUT", "/api/auth/password", 400, token=a["accessToken"],
            body={"oldPassword": NEW_PASSWORD, "newPassword": PASSWORD}, code="ERR-2713")
    request(port, "PUT", "/api/auth/password", 400, token=a["accessToken"],
            body={"oldPassword": PASSWORD, "newPassword": PASSWORD}, code="ERR-2714")
    request(port, "PUT", "/api/auth/password", 204, token=a["accessToken"],
            body={"oldPassword": PASSWORD, "newPassword": NEW_PASSWORD})
    request(port, "GET", "/api/students", 401, token=a["accessToken"], code="ERR-2704")
    request(port, "POST", "/api/auth/login", 401, body={"login": "verify_alice", "password": PASSWORD},
            code="ERR-2701")
    pair(port, "verify_alice", NEW_PASSWORD)
    mark(10, "password change revokes prior tokens and accepts only the new password")

    request(port, "PATCH", f"/api/admin/accounts/{bob['id']}/disable", 200, token=bearer)
    request(port, "GET", "/api/students", 401, token=bob_login["accessToken"], code="ERR-2704")
    request(port, "POST", "/api/auth/login", 403, body={"login": "verify_bob", "password": PASSWORD}, code="ERR-2708")
    request(port, "PATCH", f"/api/admin/accounts/{bob['id']}/enable", 200, token=bearer)
    request(port, "PATCH", f"/api/admin/accounts/{manager['id']}/role", 200,
            token=bearer, body={"role": "MANAGER"})
    manager_token = pair(port, "verify_manager")["accessToken"]
    assert len(request(port, "GET", "/api/admin/accounts?role=MANAGER", 200, token=bearer)) == 1
    request(port, "GET", "/api/users", 200, token=manager_token)
    request(port, "PATCH", f"/api/admin/accounts/{manager['id']}/disable", 403, token=manager_token, code="ERR-2707")
    me = request(port, "GET", "/api/auth/me", 200, token=bearer)
    request(port, "PATCH", f"/api/admin/accounts/{me['id']}/disable", 409, token=bearer, code="ERR-2715")
    mark(11, "admin disable revokes tokens; next login is forbidden; enable and role rules work")

    short_port = port + 1
    start(short_port, "2s")
    short_token = pair(short_port, "verify_alice", NEW_PASSWORD)["accessToken"]
    time.sleep(max(0, payload(short_token)["exp"] - time.time()) + 0.25)
    request(short_port, "GET", "/api/students", 401, token=short_token, code="ERR-2702", trace=True)
    mark(12, "a real short-lived access token expires with ERR-2702")

    expiry_jti, expiry_sid = uuid4(), uuid4()
    sql(f"""insert into auth_tokens (jti, session_id, token_type, account_id, issued_at, session_started_at, expires_at)
            values ('{expiry_jti}','{expiry_sid}','ACCESS',{alice['id']},now()-interval '2 hours',
                    now()-interval '2 hours',now()-interval '1 hour');
            insert into token_blacklist(jti, account_id, token_type, reason, expires_at, blacklisted_at)
            values ('{expiry_jti}',{alice['id']},'ACCESS','LOGOUT',now()-interval '1 hour',now()-interval '2 hours')""")
    for _ in range(15):
        if sql(f"""select (select count(*) from auth_tokens where jti='{expiry_jti}')
                    +(select count(*) from token_blacklist where jti='{expiry_jti}')""") == "0":
            break
        time.sleep(0.3)
    else:
        raise AssertionError("cleanup did not remove expired rows")
    assert any("rows deleted" in log.read_text(encoding="utf8", errors="replace") for log in LOGS)
    mark(13, "scheduled cleanup removes expired rows in both tables and logs counts")

    swagger = request(port, "GET", "/swagger-ui/index.html", 200)
    assert b"swagger-ui" in swagger.lower()
    docs = request(port, "GET", "/v3/api-docs", 200)
    assert docs["components"]["securitySchemes"]["bearerAuth"]["scheme"] == "bearer"
    assert docs["security"] == [{"bearerAuth": []}]
    for path in ("register", "login", "refresh"):
        assert docs["paths"][f"/api/auth/{path}"]["post"]["security"] == []
    protected = docs["paths"]["/api/students"]["get"]["responses"]
    assert "401" in protected and "403" in protected
    request(port, "GET", "/api/students", 200, token=bearer)
    mark(15, "Swagger UI and OpenAPI Bearer scheme, public operations and security responses")

    assert set(access_claims) == {"sub", "jti", "sid", "type", "iss", "iat", "exp", "role"}
    assert set(refresh_claims) == set(access_claims) - {"role"}
    assert access_claims["sub"] == ADMIN and access_claims["role"] == "ADMIN"
    assert access_claims["iss"] == "school-api" and access_claims["type"] == "ACCESS"
    assert refresh_claims["type"] == "REFRESH"
    mark(16, "local payload inspection confirms required claims and no password or email")

    race = pair(port, "verify_bob")
    with ThreadPoolExecutor(max_workers=2) as pool:
        responses = list(pool.map(lambda _: rotate(port, race["refreshToken"], (200, 401)), range(2)))
    assert sum("accessToken" in reply for reply in responses) == 1
    assert sum(reply.get("code") == "ERR-2706" for reply in responses) == 1
    assert sql(f"select count(*) from auth_tokens where account_id={bob['id']} and not revoked") == "0"
    print("Extra PASS concurrent refresh issues just one pair and reuse revokes it", flush=True)

    login_body = {"login": "verify_manager", "password": NEW_PASSWORD}
    for _ in range(2):
        request(port, "POST", "/api/auth/login", 401, body=login_body, code="ERR-2701")
    pair(port, "verify_manager")
    assert sql(f"select failed_login_attempts from accounts where id={manager['id']}") == "0"
    for _ in range(4):
        request(port, "POST", "/api/auth/login", 401, body=login_body, code="ERR-2701")
    request(port, "POST", "/api/auth/login", 423, body=login_body, code="ERR-2709")
    request(port, "POST", "/api/auth/login", 423,
            body={"login": "verify_manager", "password": PASSWORD}, code="ERR-2709")
    assert sql(f"""select count(*) from accounts where id={manager['id']}
                 and failed_login_attempts=5 and locked_until > now() + interval '14 minutes'
                 and locked_until <= now() + interval '15 minutes'""") == "1"
    sql(f"update accounts set locked_until=now()-interval '1 second' where id={manager['id']}")
    pair(port, "verify_manager")
    assert sql(f"select failed_login_attempts from accounts where id={manager['id']}") == "0"
    print("Bonus PASS failure counter resets on success; fifth failure locks for 15 minutes", flush=True)

    cross = pair(port, "verify_bob")["accessToken"]
    request(short_port, "GET", "/api/students", 200, token=cross)
    request(port, "POST", "/api/auth/logout", 204, token=cross)
    request(short_port, "GET", "/api/students", 401, token=cross, code="ERR-2704")
    print("Bonus PASS another JVM rejects a newly revoked token after a previous miss", flush=True)

    request(port, "GET", "/api/users/by-email?email=private_marker%40example.test", 404, token=bearer)
    logs = "\n".join(log.read_text(encoding="utf8", errors="replace") for log in LOGS)
    for secret in [PASSWORD, NEW_PASSWORD, ADMIN_PASSWORD, TEST_KEY, *TOKENS,
                   "verify_admin@example.test", "verify_alice@example.test", "private_marker@example.test"]:
        assert secret not in logs, "sensitive value found in application log"
    assert "[verify_admin]" in logs and "accessToken=***" in logs
    mark(14, "credentials, email, signing key and full JWT values absent from logs")
    assert PASSED == set(range(1, 17))
    print("16/16 acceptance scenarios passed.", flush=True)


if __name__ == "__main__":
    assert JAR.is_file(), "Build bootJar first"
    docker("createdb", "-U", "postgres", DB)
    try:
        start(18089)
        run(18089)
    finally:
        for process in reversed(PROCESSES):
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()
        docker("dropdb", "-U", "postgres", DB)
