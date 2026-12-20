import os
os.environ["FOLDER_ID"]="music"
from unittest.mock import patch, Mock
import main

client=main.app.test_client()
def reply(data):
    return Mock(json=lambda:data)

with patch.object(main,"drive") as get:
    get.side_effect=[reply({"nextPageToken":"more"}),reply({"files":[dict(id="x",name="track",mimeType="audio/mpeg")]})]
    assert client.get("/songs").json==[dict(id="x",name="track")]
    for parent,deleted,mime in [("private",False,"audio/mpeg"),("music",True,"audio/mpeg"),("music",False,"text/plain")]:
        get.side_effect=[reply(dict(parents=[parent],trashed=deleted,mimeType=mime))]
        assert client.get("/stream/x").status_code==404
    meta=reply(dict(parents=["music"],trashed=False,mimeType="audio/mpeg"))
    media=Mock(status_code=206,headers={"Content-Range":"bytes 2-3/4"})
    media.iter_content.return_value=iter([b"ab"])
    get.side_effect=[meta,media]
    res=client.get("/stream/x",headers={"Range":"bytes=2-"})
    assert res.status_code==206 and res.data==b"ab"
    assert get.call_args.kwargs["headers"]["Range"]=="bytes=2-"
    print("PASS")
