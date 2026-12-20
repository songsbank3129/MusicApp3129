import os, re, threading
from flask import Flask, request, abort, Response, jsonify
import google.auth
from google.auth import impersonated_credentials
from google.auth.transport.requests import AuthorizedSession
from requests import RequestException

app = Flask(__name__)
folder = os.environ["FOLDER_ID"]
assert re.fullmatch(r"[a-zA-Z0-9_-]+", folder)
state = threading.local()
api = "https://www.googleapis.com/drive/v3/files"

def drive(path="", **kwargs):
    if not hasattr(state, "client"):
        source, _ = google.auth.default(scopes=["https://www.googleapis.com/auth/cloud-platform"])
        creds = impersonated_credentials.Credentials(
            source_credentials=source, target_principal=os.environ["DRIVE_READER"],
            target_scopes=["https://www.googleapis.com/auth/drive.readonly"])
        state.client = AuthorizedSession(creds)
    try:
        result = state.client.get(api + path, timeout=(5, 35), **kwargs)
    except RequestException:
        abort(502)
    if result.status_code not in (200, 206):
        result.close()
        abort(404 if result.status_code in (403,404) else 502)
    return result

@app.get("/songs")
def songs():
    params = dict(q=f"'{folder}' in parents and trashed=false and mimeType contains 'audio/'",
                  fields="nextPageToken,files(id,name,mimeType)", orderBy="name", pageSize=1000)
    items = []
    while True:
        page = drive(params=params).json()
        items.extend(dict(id=f["id"],name=f["name"]) for f in page.get("files",[])
                     if f["mimeType"].startswith("audio/"))
        if not page.get("nextPageToken"):
            return jsonify(items)
        params["pageToken"] = page["nextPageToken"]

@app.get("/stream/<song>")
def stream(song):
    if not re.fullmatch(r"[a-zA-Z0-9_-]+",song):
        abort(404)
    path = "/" + song
    info = drive(path, params={"fields":"parents,trashed,mimeType"}).json()
    if (folder not in info.get("parents",[]) or info.get("trashed",True)
            or not info.get("mimeType","").startswith("audio/")):
        abort(404)
    headers = {}
    if "Range" in request.headers:
        value = request.headers["Range"]
        if not re.fullmatch(r"bytes=(?:[0-9]+-[0-9]*|-[0-9]+)", value):
            abort(416)
        headers["Range"] = value
    media = drive(path, params={"alt":"media"}, headers=headers, stream=True)
    safe = {k:media.headers[k] for k in ("Content-Length","Content-Range") if k in media.headers}
    safe.update({"Accept-Ranges":"bytes","Cache-Control":"no-store","X-Content-Type-Options":"nosniff"})
    response = Response(media.iter_content(65536),status=media.status_code,
                        headers=safe,content_type=info["mimeType"])
    response.call_on_close(media.close)
    return response

@app.get("/")
def home():
    return app.send_static_file("index.html")

@app.after_request
def public_catalog(response):
    if request.path == "/songs":
        response.headers["Access-Control-Allow-Origin"] = "*"
    return response
