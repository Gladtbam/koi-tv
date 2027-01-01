#!/usr/bin/env python3
"""给 RealJellyfinTest 准备一个真的 Jellyfin：放好影片，走完第一次设置，建好账号和媒体库。

用法：
  setup-test-jellyfin.py media <目录>               在目录里放好影片
  setup-test-jellyfin.py server <地址> <影片目录>    设置刚装好的服务器，影片目录是服务器看到的路径

只用来设置测试时临时开的服务器：账号和密码都写在这里和 RealJellyfinTest 里。CI 由 start-test-jellyfin.sh 调用。
"""
import json
import os
import shutil
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

FILM = os.path.join(os.path.dirname(__file__), "..", "app", "src", "androidTest", "assets", "film.mkv")

# 各放在自己的媒体库里，首页上各是一行，测试按下键就能找到
LIBRARIES = {"影片": ("films", "测试影片"), "要删的": ("doomed", "待删除的影片")}
ADMIN = ("admin", "admin-password")
USERS = {"koi": "koi-password", "guest": "guest-password"}

AUTHORIZATION = 'MediaBrowser Client="Koi test setup", Device="CI", DeviceId="koi-test-setup", Version="1"'
START_SECONDS = 120
SCAN_SECONDS = 90


def put_media(root):
    for folder, title in LIBRARIES.values():
        name = f"{title} (2026)"
        target = os.path.join(root, folder, name)
        os.makedirs(target, exist_ok=True)
        shutil.copyfile(FILM, os.path.join(target, f"{name}.mkv"))
        with open(os.path.join(target, f"{name}.nfo"), "w", encoding="utf-8") as nfo:
            nfo.write(
                f'<?xml version="1.0" encoding="utf-8"?><movie><title>{title}</title><year>2026</year>'
                "<plot>自动测试用的影片。</plot></movie>"
            )


class Server:
    def __init__(self, address):
        self.address = address.rstrip("/")
        self.token = None

    def request(self, method, path, body=None):
        authorization = AUTHORIZATION + (f', Token="{self.token}"' if self.token else "")
        request = urllib.request.Request(
            self.address + path,
            method=method,
            data=None if body is None else json.dumps(body).encode(),
            headers={"Content-Type": "application/json", "Authorization": authorization},
        )
        with urllib.request.urlopen(request, timeout=30) as answer:
            content = answer.read()
        return json.loads(content) if content else None

    def wait_until_started(self):
        """刚启动时先连不上，再回 503，数据库建好才能用。"""
        deadline = time.monotonic() + START_SECONDS
        while True:
            try:
                info = self.request("GET", "/System/Info/Public")
                self.request("GET", "/Startup/Configuration")
                return info
            except (OSError, ValueError) as error:
                if isinstance(error, urllib.error.HTTPError) and error.code == 401:
                    sys.exit("这台服务器已经设置过了，要用刚装好的")
                if time.monotonic() > deadline:
                    sys.exit(f"Jellyfin 没有启动好：{error}")
                time.sleep(1)

    def set_up(self, media):
        info = self.wait_until_started()
        print("Jellyfin", info["Version"])
        language = {"UICulture": "zh-CN", "MetadataCountryCode": "CN", "PreferredMetadataLanguage": "zh"}
        self.request("POST", "/Startup/Configuration", {**language, "ServerName": "Koi 测试"})
        # 读一次才会建好第一个用户
        self.request("GET", "/Startup/User")
        self.request("POST", "/Startup/User", {"Name": ADMIN[0], "Password": ADMIN[1]})
        self.request("POST", "/Startup/Complete")
        signed_in = self.request("POST", "/Users/AuthenticateByName", {"Username": ADMIN[0], "Pw": ADMIN[1]})
        self.token = signed_in["AccessToken"]

        # 影片只有一分钟，平时太短的不记进度
        configuration = self.request("GET", "/System/Configuration")
        configuration.update(MinResumeDurationSeconds=0, MinResumePct=0)
        self.request("POST", "/System/Configuration", configuration)

        for name, password in USERS.items():
            user = self.request("POST", "/Users/New", {"Name": name, "Password": password})
            policy = user["Policy"]
            policy.update(EnableContentDeletion=name == "koi", SyncPlayAccess="CreateAndJoinGroups")
            self.request("POST", f"/Users/{user['Id']}/Policy", policy)

        for library, (folder, _) in LIBRARIES.items():
            # 不去网上找资料和图片
            offline = {"Type": "Movie", "MetadataFetchers": [], "ImageFetchers": []}
            options = {
                "Enabled": True,
                "EnableInternetProviders": False,
                "PathInfos": [{"Path": f"{media.rstrip('/')}/{folder}"}],
                "TypeOptions": [offline],
            }
            query = urllib.parse.urlencode({"name": library, "collectionType": "movies", "refreshLibrary": "false"})
            self.request("POST", f"/Library/VirtualFolders?{query}", {"LibraryOptions": options})
        self.request("POST", "/Library/Refresh")
        self.wait_until_scanned()

    def wait_until_scanned(self):
        """影片都有了，时长也读出来了。"""
        deadline = time.monotonic() + SCAN_SECONDS
        while True:
            found = self.request("GET", "/Items?recursive=true&includeItemTypes=Movie")["Items"]
            ready = [item["Name"] for item in found if item.get("RunTimeTicks")]
            if len(ready) == len(LIBRARIES):
                print("影片：", "、".join(ready))
                return
            if time.monotonic() > deadline:
                sys.exit(f"媒体库没有扫描好，只有：{ready}")
            time.sleep(1)


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "media":
        put_media(sys.argv[2])
    elif len(sys.argv) == 4 and sys.argv[1] == "server":
        Server(sys.argv[2]).set_up(sys.argv[3])
    else:
        sys.exit(__doc__)
