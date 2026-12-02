import os, json, sqlite3, secrets, hashlib, hmac, time
from datetime import datetime, timezone
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
from urllib.parse import urlparse, parse_qs
from http.cookies import SimpleCookie
from getpass import getpass

DB = "network.db"
HOST = "127.0.0.1"
PORT = 8000
sessions = {}

def now():
    return datetime.now(timezone.utc).isoformat()

def connect():
    c = sqlite3.connect(DB)
    c.row_factory = sqlite3.Row
    c.execute("PRAGMA foreign_keys=ON")
    return c

def password_hash(password, salt=None):
    salt = salt or secrets.token_bytes(16)
    value = hashlib.pbkdf2_hmac(
        "sha256", password.encode(), salt, 200000
    )
    return salt.hex() + ":" + value.hex()

def password_verify(password, stored):
    try:
        salt, expected = stored.split(":")
        actual = hashlib.pbkdf2_hmac(
            "sha256", password.encode(),
            bytes.fromhex(salt), 200000
        )
        return hmac.compare_digest(actual.hex(), expected)
    except Exception:
        return False

def database_init():
    c = connect()
    c.executescript("""
    CREATE TABLE IF NOT EXISTS admins(
        id INTEGER PRIMARY KEY,
        username TEXT UNIQUE NOT NULL,
        password TEXT NOT NULL
    );

    CREATE TABLE IF NOT EXISTS devices(
        id INTEGER PRIMARY KEY,
        name TEXT NOT NULL,
        kind TEXT DEFAULT 'Android',
        os TEXT DEFAULT 'Android',
        token TEXT UNIQUE NOT NULL,
        battery INTEGER,
        online INTEGER DEFAULT 0,
        last_seen TEXT
    );

    CREATE TABLE IF NOT EXISTS records(
        id INTEGER PRIMARY KEY,
        device_id INTEGER NOT NULL,
        category TEXT NOT NULL,
        payload TEXT NOT NULL,
        created_at TEXT NOT NULL,
        FOREIGN KEY(device_id) REFERENCES devices(id)
    );

    CREATE TABLE IF NOT EXISTS activity(
        id INTEGER PRIMARY KEY,
        device_id INTEGER,
        event TEXT NOT NULL,
        created_at TEXT NOT NULL
    );
    """)
    exists = c.execute(
        "SELECT id FROM admins LIMIT 1"
    ).fetchone()
    c.commit()
    c.close()

    if not exists:
        print("\n=== إنشاء حساب المدير ===")
        username = input("اسم المستخدم [admin]: ").strip() or "admin"
        while True:
            password = getpass("كلمة المرور (12 حرفاً على الأقل): ")
            if len(password) >= 12:
                break
            print("كلمة المرور قصيرة، حاول مرة أخرى.")
        c = connect()
        c.execute(
            "INSERT INTO admins(username,password) VALUES(?,?)",
            (username, password_hash(password))
        )
        c.commit()
        c.close()
        print("تم إنشاء حساب المدير.")

def log(c, device_id, event):
    c.execute(
        "INSERT INTO activity(device_id,event,created_at) VALUES(?,?,?)",
        (device_id, event, now())
    )

LOGIN_HTML = r"""
<!doctype html>
<html lang="ar" dir="rtl">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>دخول المدير</title>
<style>
*{box-sizing:border-box}
body{margin:0;background:#080d18;color:white;font-family:Arial;
display:grid;place-items:center;min-height:100vh}
main{width:90%;max-width:390px;padding:28px;
background:#111b2d;border:1px solid #2563eb;border-radius:18px}
h2{text-align:center}
input,button{width:100%;padding:14px;margin:9px 0;
border-radius:9px}
input{background:#080d18;border:1px solid #334155;color:white}
button{background:#2563eb;border:0;color:white;font-weight:bold}
.error{color:#fb7185}
</style>
<main>
<h2>⚙ منظّم الشبكات</h2>
<p>تسجيل دخول المدير</p>
<form method="post" action="/login">
<input name="username" placeholder="اسم المستخدم" required>
<input name="password" type="password" placeholder="كلمة المرور" required>
<button>تسجيل الدخول</button>
</form>
<p class="error">ERROR_TEXT</p>
</main>
</html>
"""

DASHBOARD = r"""
<!doctype html>
<html lang="ar" dir="rtl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>منظّم الشبكات</title>
<style>
*{box-sizing:border-box}
body{margin:0;background:#080d18;color:#e5e7eb;font-family:Arial}
header{background:#111b2d;padding:17px;display:flex;
justify-content:space-between;align-items:center}
h1{font-size:21px}
button{background:#2563eb;color:white;border:0;
padding:11px 14px;border-radius:8px;cursor:pointer}
nav{display:flex;gap:8px;overflow:auto;padding:12px;background:#0d1524}
nav button{white-space:nowrap;background:#1e293b}
nav button.active{background:#2563eb}
main{padding:16px;max-width:1100px;margin:auto}
.cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(140px,1fr));gap:12px}
.card,.panel{background:#111b2d;border:1px solid #26364e;
border-radius:13px;padding:16px;margin-bottom:13px}
.number{font-size:27px;color:#60a5fa;margin-top:10px}
.green{color:#4ade80}
input{padding:12px;background:#080d18;color:white;
border:1px solid #334155;border-radius:8px;margin:5px}
table{width:100%;border-collapse:collapse;min-width:500px}
td,th{text-align:right;padding:10px;border-bottom:1px solid #334155}
.scroller{overflow:auto}
pre{white-space:pre-wrap;overflow-wrap:anywhere}
.muted{color:#94a3b8}
</style>
</head>
<body>
<header>
<h1>⚙ منظّم الشبكات</h1>
<button id="logout">خروج</button>
</header>

<nav>
<button class="active" data-tab="home">الرئيسية</button>
<button data-tab="devices">الأجهزة</button>
<button data-tab="location">الموقع</button>
<button data-tab="apps">التطبيقات</button>
<button data-tab="files">الملفات</button>
<button data-tab="contacts">جهات الاتصال</button>
<button data-tab="sms">الرسائل</button>
<button data-tab="notifications">الإشعارات</button>
<button data-tab="permissions">الصلاحيات</button>
<button data-tab="activity">النشاط</button>
</nav>

<main>
<section id="home">
<h2>الرئيسية</h2>
<div class="cards">
<div class="card">الأجهزة المسجلة<div class="number" id="total">0</div></div>
<div class="card">المتصلة<div class="number" id="online">0</div></div>
<div class="card">السجلات<div class="number" id="records">0</div></div>
<div class="card">حالة الخادم<div class="number green">يعمل</div></div>
</div>
<div class="panel">
<h3>آخر النشاطات</h3>
<div id="recent"></div>
</div>
</section>

<section id="devices" hidden>
<h2>الأجهزة</h2>
<div class="panel">
<form id="add">
<input name="name" placeholder="اسم الجهاز" required>
<input name="kind" value="Android" placeholder="النوع">
<button>إضافة جهاز</button>
</form>
<div id="newtoken"></div>
</div>
<div class="panel scroller" id="deviceTable"></div>
</section>

<section id="records" hidden>
<h2 id="recordTitle">البيانات المشتركة</h2>
<div class="panel">
<input id="search" placeholder="البحث">
<div id="recordTable"></div>
</div>
</section>

<section id="activity" hidden>
<h2>سجل النشاط</h2>
<div class="panel scroller" id="activityTable"></div>
</section>
</main>

<script>
const csrf = "CSRF_TOKEN";
const names = {
location:"الموقع الجغرافي",
apps:"التطبيقات",
files:"الملفات",
contacts:"جهات الاتصال",
sms:"الرسائل النصية",
notifications:"الإشعارات",
permissions:"الصلاحيات"
};

async function api(url, options={}) {
    options.headers = {
        ...(options.headers || {}),
        "X-CSRF-Token": csrf
    };
    const r = await fetch(url, options);
    if(r.status === 401) {
        location.href="/login";
        return null;
    }
    if(!r.ok) throw Error(await r.text());
    return r.json();
}

function table(container, rows, columns) {
    container.replaceChildren();
    if(!rows.length) {
        container.textContent="لا توجد بيانات";
        return;
    }
    const t=document.createElement("table");
    const head=document.createElement("tr");
    columns.forEach(col=>{
        const th=document.createElement("th");
        th.textContent=col[1];
        head.appendChild(th);
    });
    t.appendChild(head);

    rows.forEach(row=>{
        const tr=document.createElement("tr");
        columns.forEach(col=>{
            const td=document.createElement("td");
            td.textContent=row[col[0]] ?? "—";
            tr.appendChild(td);
        });
        t.appendChild(tr);
    });
    container.appendChild(t);
}

async function load() {
    const data=await api("/api/overview");
    if(!data)return;

    document.getElementById("total").textContent=data.devices.length;
    document.getElementById("online").textContent=
        data.devices.filter(x=>x.online).length;
    document.getElementById("records").textContent=data.total_records;

    table(document.getElementById("deviceTable"),
        data.devices.map(x=>({
            ...x,
            online:x.online?"متصل":"غير متصل"
        })),
        [
            ["id","الرقم"],["name","الجهاز"],["kind","النوع"],
            ["online","الحالة"],["battery","البطارية"],
            ["last_seen","آخر اتصال"]
        ]
    );

    const recent=document.getElementById("recent");
    recent.replaceChildren();
    data.activities.slice(0,10).forEach(x=>{
        const p=document.createElement("p");
        p.textContent=x.event+" — "+x.created_at;
        recent.appendChild(p);
    });

    table(document.getElementById("activityTable"),
        data.activities,
        [
            ["device_id","الجهاز"],
            ["event","العملية"],
            ["created_at","الوقت"]
        ]
    );
}

async function showRecords(category) {
    document.getElementById("recordTitle").textContent=names[category];
    const rows=await api("/api/records?category="+category);
    if(!rows)return;

    const search=document.getElementById("search");
    const output=document.getElementById("recordTable");

    function draw() {
        output.replaceChildren();
        const q=search.value.toLowerCase();
        const filtered=rows.filter(x=>
            (x.device_name+JSON.stringify(x.payload)).toLowerCase().includes(q)
        );

        filtered.forEach(x=>{
            const box=document.createElement("div");
            box.className="panel";
            const title=document.createElement("b");
            title.textContent=x.device_name+" — "+x.created_at;
            const pre=document.createElement("pre");
            pre.textContent=JSON.stringify(x.payload,null,2);
            box.append(title,pre);
            output.appendChild(box);
        });
        if(!filtered.length)output.textContent="لا توجد بيانات مشتركة";
    }

    search.value="";
    search.oninput=draw;
    draw();
}

document.querySelectorAll("nav button").forEach(btn=>{
    btn.addEventListener("click",async()=>{
        document.querySelectorAll("nav button").forEach(x=>x.classList.remove("active"));
        btn.classList.add("active");
        document.querySelectorAll("main section").forEach(x=>x.hidden=true);

        const tab=btn.dataset.tab;
        if(names[tab]){
            document.getElementById("records").hidden=false;
            await showRecords(tab);
        }else{
            document.getElementById(tab).hidden=false;
        }
    });
});

document.getElementById("add").addEventListener("submit",async e=>{
    e.preventDefault();
    const form=new URLSearchParams(new FormData(e.target));
    const result=await api("/api/devices",{
        method:"POST",
        headers:{"Content-Type":"application/x-www-form-urlencoded"},
        body:form.toString()
    });
    if(!result)return;

    const box=document.getElementById("newtoken");
    box.replaceChildren();
    const p=document.createElement("p");
    p.className="green";
    p.textContent="تم إنشاء الجهاز. احفظ رمز الربط:";
    const pre=document.createElement("pre");
    pre.textContent=result.token;
    box.append(p,pre);
    e.target.reset();
    await load();
});

document.getElementById("logout").onclick=async()=>{
    await api("/logout",{method:"POST"});
    location.href="/login";
};

load();
setInterval(load,20000);
</script>
</body>
</html>
"""

class Handler(BaseHTTPRequestHandler):

    def send_data(self, data, content_type="application/json; charset=utf-8",
                  status=200, headers=None):
        if isinstance(data,str):
            data=data.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type",content_type)
        self.send_header("Content-Length",str(len(data)))
        self.send_header("Cache-Control","no-store")
        if headers:
            for k,v in headers.items():
                self.send_header(k,v)
        self.end_headers()
        self.wfile.write(data)

    def json(self,obj,status=200):
        self.send_data(
            json.dumps(obj,ensure_ascii=False),
            status=status
        )

    def redirect(self,path):
        self.send_response(303)
        self.send_header("Location",path)
        self.send_header("Content-Length","0")
        self.end_headers()

    def body(self):
        length=int(self.headers.get("Content-Length","0"))
        if length>1024*1024:
            raise ValueError("حجم الطلب أكبر من المسموح")
        return self.rfile.read(length)

    def form(self):
        values=parse_qs(self.body().decode(),keep_blank_values=True)
        return {k:v[0] for k,v in values.items()}

    def get_session(self):
        cookie=SimpleCookie()
        cookie.load(self.headers.get("Cookie",""))
        morsel=cookie.get("mn_session")
        if not morsel:
            return None
        sid=morsel.value
        session=sessions.get(sid)
        if not session:
            return None
        if session["expires"]<time.time():
            sessions.pop(sid,None)
            return None
        session["expires"]=time.time()+3600
        return session

    def require_admin(self):
        session=self.get_session()
        if not session:
            self.json({"error":"تسجيل الدخول مطلوب"},401)
            return None
        return session

    def check_csrf(self,session):
        if self.headers.get("X-CSRF-Token") != session["csrf"]:
            self.json({"error":"رمز حماية الطلب غير صالح"},403)
            return False
        return True

    def do_GET(self):
        path=urlparse(self.path)
        route=path.path

        if route=="/api/health":
            return self.json({"status":"ok","system":"منظّم الشبكات"})

        if route=="/login":
            return self.send_data(LOGIN_HTML.replace(
                "ERROR_TEXT",""
            ),"text/html; charset=utf-8")

        if route=="/":
            session=self.get_session()
            if not session:
                return self.redirect("/login")
            page=DASHBOARD.replace("CSRF_TOKEN",session["csrf"])
            return self.send_data(page,"text/html; charset=utf-8")

        if route=="/api/overview":
            session=self.require_admin()
            if not session:return
            c=connect()
            devices=[dict(x) for x in c.execute(
                "SELECT * FROM devices ORDER BY id DESC"
            ).fetchall()]
            for d in devices:
                try:
                    last=datetime.fromisoformat(d["last_seen"])
                    d["online"]=bool(
                        d["online"] and
                        (datetime.now(timezone.utc)-last).total_seconds()<120
                    )
                except Exception:
                    d["online"]=False
            total=c.execute(
                "SELECT COUNT(*) n FROM records"
            ).fetchone()["n"]
            activities=[dict(x) for x in c.execute(
                "SELECT * FROM activity ORDER BY id DESC LIMIT 50"
            ).fetchall()]
            c.close()
            return self.json({
                "devices":devices,
                "total_records":total,
                "activities":activities
            })

        if route=="/api/records":
            session=self.require_admin()
            if not session:return
            query=parse_qs(path.query)
            category=query.get("category",[""])[0]
            c=connect()
            rows=c.execute("""
                SELECT records.*,devices.name device_name
                FROM records JOIN devices ON devices.id=records.device_id
                WHERE (?='' OR category=?)
                ORDER BY records.id DESC LIMIT 300
            """,(category,category)).fetchall()
            c.close()
            result=[]
            for row in rows:
                item=dict(row)
                item["payload"]=json.loads(item["payload"])
                result.append(item)
            return self.json(result)

        return self.json({"error":"غير موجود"},404)

    def do_POST(self):
        route=urlparse(self.path).path

        if route=="/login":
            try:
                data=self.form()
                c=connect()
                user=c.execute(
                    "SELECT * FROM admins WHERE username=?",
                    (data.get("username",""),)
                ).fetchone()
                c.close()

                if not user or not password_verify(
                    data.get("password",""),user["password"]
                ):
                    return self.send_data(
                        LOGIN_HTML.replace(
                            "ERROR_TEXT","اسم المستخدم أو كلمة المرور غير صحيحة"
                        ),
                        "text/html; charset=utf-8",401
                    )

                sid=secrets.token_urlsafe(32)
                csrf=secrets.token_urlsafe(24)
                sessions[sid]={
                    "admin":user["id"],
                    "csrf":csrf,
                    "expires":time.time()+3600
                }
                return self.redirect_cookie("/",sid)
            except Exception as e:
                return self.json({"error":str(e)},400)

        session=self.require_admin()
        if not session:return
        if not self.check_csrf(session):return

        if route=="/logout":
            cookie=SimpleCookie()
            cookie.load(self.headers.get("Cookie",""))
            if cookie.get("mn_session"):
                sessions.pop(cookie["mn_session"].value,None)
            self.send_response(200)
            self.send_header("Set-Cookie",
                "mn_session=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict")
            self.send_header("Content-Length","0")
            self.end_headers()
            return

        if route=="/api/devices":
            try:
                data=self.form()
                name=data.get("name","").strip()
                kind=data.get("kind","Android").strip()
                if not name:
                    return self.json({"error":"اسم الجهاز مطلوب"},400)

                token=secrets.token_urlsafe(32)
                c=connect()
                cur=c.execute("""
                    INSERT INTO devices(name,kind,token,last_seen)
                    VALUES(?,?,?,?)
                """,(name,kind,token,now()))
                did=cur.lastrowid
                log(c,did,"تم تسجيل جهاز جديد")
                c.commit()
                c.close()
                return self.json({
                    "id":did,"name":name,"token":token
                })
            except Exception as e:
                return self.json({"error":str(e)},400)

        if route=="/api/sync":
            return self.json({
                "error":"مزامنة البيانات تتطلب مصادقة الجهاز، وليس جلسة المدير"
            },403)

        return self.json({"error":"غير موجود"},404)

    def redirect_cookie(self,path,sid):
        self.send_response(303)
        self.send_header("Location",path)
        self.send_header(
            "Set-Cookie",
            "mn_session="+sid+
            "; Path=/; Max-Age=3600; HttpOnly; SameSite=Strict"
        )
        self.send_header("Content-Length","0")
        self.end_headers()

    def do_DELETE(self):
        route=urlparse(self.path).path
        session=self.require_admin()
        if not session:return
        if not self.check_csrf(session):return

        if route.startswith("/api/devices/"):
            try:
                did=int(route.rsplit("/",1)[1])
                c=connect()
                c.execute("DELETE FROM records WHERE device_id=?",(did,))
                c.execute("DELETE FROM activity WHERE device_id=?",(did,))
                c.execute("DELETE FROM devices WHERE id=?",(did,))
                c.commit()
                c.close()
                return self.json({"ok":True})
            except Exception:
                return self.json({"error":"رقم الجهاز غير صالح"},400)

        return self.json({"error":"غير موجود"},404)

    def do_PUT(self):
        route=urlparse(self.path).path
        if route=="/api/heartbeat":
            return self.heartbeat()
        return self.json({"error":"غير موجود"},404)

    def heartbeat(self):
        auth=self.headers.get("Authorization","")
        if not auth.startswith("Bearer "):
            return self.json({"error":"رمز الجهاز مطلوب"},401)

        token=auth[7:]
        try:
            data=self.form()
            battery=int(data.get("battery","-1"))
        except Exception:
            return self.json({"error":"بيانات غير صالحة"},400)

        c=connect()
        device=c.execute(
            "SELECT * FROM devices WHERE token=?",(token,)
        ).fetchone()
        if not device:
            c.close()
            return self.json({"error":"رمز جهاز غير صحيح"},403)

        c.execute("""
            UPDATE devices SET online=1,last_seen=?,battery=?
            WHERE id=?
        """,(now(),battery if 0<=battery<=100 else None,device["id"]))
        log(c,device["id"],"اتصال الجهاز")
        c.commit()
        c.close()
        return self.json({"ok":True,"server_time":now()})

    def log_message(self,format,*args):
        print("[HTTP]",format%args)

def main():
    database_init()
    server=ThreadingHTTPServer((HOST,PORT),Handler)
    print("\n================================")
    print("منظّم الشبكات يعمل الآن")
    print("لوحة التحكم: http://127.0.0.1:8000")
    print("فحص الخادم: http://127.0.0.1:8000/api/health")
    print("الخادم محلي على هذا الهاتف فقط.")
    print("لإيقافه اضغط CTRL+C")
    print("================================\n")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nتم إيقاف الخادم.")
    finally:
        server.server_close()

if __name__=="__main__":
    main()
