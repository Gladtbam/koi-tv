#!/usr/bin/env python3
"""给 RealJellyfinTest、RealEmbyTest 准备一个真的服务器：放好影片，走完第一次设置，建好账号和媒体库。

用法：
  setup-test-server.py media <目录>                            在目录里放好影片
  setup-test-server.py jellyfin|emby <地址> <影片目录>          设置刚装好的服务器，影片目录是服务器看到的路径

只用来设置测试时临时开的服务器：账号和密码都写在这里和 RealServer 里。CI 由 start-test-server.sh 调用。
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
SERVER_NAME = "Koi 测试"

CREDENTIALS = 'Client="Koi test setup", Device="CI", DeviceId="koi-test-setup", Version="1"'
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
    """两种服务器一样的部分。"""

    def __init__(self, address):
        self.address = address.rstrip("/")
        self.token = None

    def authorization(self):
        """登录用的请求头。"""
        raise NotImplementedError

    def request(self, method, path, body=None):
        request = urllib.request.Request(
            self.address + path,
            method=method,
            data=None if body is None else json.dumps(body).encode(),
            headers={"Content-Type": "application/json", **self.authorization()},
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
                    sys.exit(f"服务器没有启动好：{error}")
                time.sleep(1)

    def set_up(self, media):
        info = self.wait_until_started()
        print(type(self).__name__, info["Version"])
        self.create_admin()
        signed_in = self.request("POST", "/Users/AuthenticateByName", {"Username": ADMIN[0], "Pw": ADMIN[1]})
        self.token = signed_in["AccessToken"]
        self.configure()
        for name, password in USERS.items():
            user = self.create_user(name, password)
            policy = {**user["Policy"], **self.policy(), "EnableContentDeletion": name == "koi"}
            self.request("POST", f"/Users/{user['Id']}/Policy", policy)
        for library, (folder, _) in LIBRARIES.items():
            self.add_library(library, f"{media.rstrip('/')}/{folder}")
        self.request("POST", "/Library/Refresh")
        self.wait_until_scanned()

    def create_admin(self):
        """走完第一次设置，留下账号 [ADMIN]。"""
        raise NotImplementedError

    def configure(self):
        """改服务器的设置。"""

    def create_user(self, name, password):
        raise NotImplementedError

    def policy(self):
        """每个账号另外要有的权限。"""
        return {}

    def add_library(self, name, path):
        raise NotImplementedError

    def wait_until_scanned(self):
        """影片都有了，时长也读出来了。"""
        deadline = time.monotonic() + SCAN_SECONDS
        while True:
            found = self.request("GET", "/Items?Recursive=true&IncludeItemTypes=Movie")["Items"]
            ready = [item["Name"] for item in found if item.get("RunTimeTicks")]
            if len(ready) == len(LIBRARIES):
                print("影片：", "、".join(ready))
                return
            if time.monotonic() > deadline:
                sys.exit(f"媒体库没有扫描好，只有：{ready}")
            time.sleep(1)


class Jellyfin(Server):
    def authorization(self):
        return {"Authorization": f"MediaBrowser {CREDENTIALS}" + (f', Token="{self.token}"' if self.token else "")}

    def create_admin(self):
        language = {"UICulture": "zh-CN", "MetadataCountryCode": "CN", "PreferredMetadataLanguage": "zh"}
        self.request("POST", "/Startup/Configuration", {**language, "ServerName": SERVER_NAME})
        # 读一次才会建好第一个用户
        self.request("GET", "/Startup/User")
        self.request("POST", "/Startup/User", {"Name": ADMIN[0], "Password": ADMIN[1]})
        self.request("POST", "/Startup/Complete")

    def configure(self):
        # 影片只有一分钟，平时太短的不记进度
        configuration = self.request("GET", "/System/Configuration")
        configuration.update(MinResumeDurationSeconds=0, MinResumePct=0)
        self.request("POST", "/System/Configuration", configuration)

    def create_user(self, name, password):
        return self.request("POST", "/Users/New", {"Name": name, "Password": password})

    def policy(self):
        return {"SyncPlayAccess": "CreateAndJoinGroups"}

    def add_library(self, name, path):
        options = {
            "Enabled": True,
            "EnableInternetProviders": False,
            "PathInfos": [{"Path": path}],
            # 不去网上找资料和图片
            "TypeOptions": [{"Type": "Movie", "MetadataFetchers": [], "ImageFetchers": []}],
        }
        query = urllib.parse.urlencode({"name": name, "collectionType": "movies", "refreshLibrary": "false"})
        self.request("POST", f"/Library/VirtualFolders?{query}", {"LibraryOptions": options})


class Emby(Server):
    """接口都在 /emby 下面。"""

    def __init__(self, address):
        super().__init__(address.rstrip("/") + "/emby")

    def authorization(self):
        headers = {"X-Emby-Authorization": f"Emby {CREDENTIALS}"}
        return {**headers, "X-Emby-Token": self.token} if self.token else headers

    def create_admin(self):
        language = {"UICulture": "zh-CN", "MetadataCountryCode": "CN", "PreferredMetadataLanguage": "zh"}
        self.request("POST", "/Startup/Configuration", language)
        self.request("GET", "/Startup/User")
        self.request("POST", "/Startup/User", {"Name": ADMIN[0], "Password": ADMIN[1]})
        self.request("POST", "/Startup/Complete")

    def configure(self):
        configuration = self.request("GET", "/System/Configuration")
        configuration.update(ServerName=SERVER_NAME)
        self.request("POST", "/System/Configuration", configuration)

    def create_user(self, name, password):
        user = self.request("POST", "/Users/New", {"Name": name})
        self.request("POST", f"/Users/{user['Id']}/Password", {"NewPw": password, "ResetPassword": False})
        return user

    def add_library(self, name, path):
        options = {
            "PathInfos": [{"Path": path}],
            # 不去网上找资料和图片
            "TypeOptions": [{"Type": "Movie", "MetadataFetchers": [], "ImageFetchers": []}],
            "EnableMarkerDetection": False,
            # 影片只有一分钟，平时太短的不记进度
            "MinResumeDurationSeconds": 0,
            "MinResumePct": 0,
        }
        library = {"Name": name, "CollectionType": "movies", "RefreshLibrary": False, "Paths": [path]}
        self.request("POST", "/Library/VirtualFolders", {**library, "LibraryOptions": options})


SERVERS = {"jellyfin": Jellyfin, "emby": Emby}

if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "media":
        put_media(sys.argv[2])
    elif len(sys.argv) == 4 and sys.argv[1] in SERVERS:
        SERVERS[sys.argv[1]](sys.argv[2]).set_up(sys.argv[3])
    else:
        sys.exit(__doc__)
