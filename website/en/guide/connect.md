# Connect and sign in

## Connect to a server

The first time you open Koi, it looks for Jellyfin and Emby servers on your local network. If it doesn't find yours (the server has discovery turned off, or it isn't on the same local network), enter the address on the right, for example `192.168.1.10:8096`, or a full address with `https://`. Emby needs version 4.8 or later.

If the TV already has this server and the address found on your local network hasn't been used before, Koi shows the address first and adds it only after you confirm. Other devices on your local network can pretend to be your server, so if you aren't sure, choose **Don't add**.

### Local network permission on Android 17

Since Android 17, an app needs your permission to connect to devices on the local network. Koi needs it to connect to a server at home, find servers, wake a server, let you sign in and send files with your phone, and receive casts. The first time Koi needs it, Koi explains why, and then the system asks. The system calls it **Nearby devices**, which means the devices on your local network.

- Without it, you can only use servers on the internet. You can allow it later in **Settings → Accounts → Local network access**. This item isn't shown once access is allowed.
- After you refuse twice, the system no longer asks. Koi then takes you to the system settings, where you allow **Nearby devices** in Koi's permissions.
- When you update from an older version, the system takes back the permission it used to give by default, so you have to allow it again once.

### Self-signed certificates

If the server uses a self-signed HTTPS certificate, Koi shows the certificate's SHA-256 fingerprint when you connect. If it matches the certificate on your server, choose **Trust certificate** to connect. You don't have to install the certificate on the TV. Koi trusts only this certificate at this address. If the certificate changes, Koi asks again, and if you haven't replaced it recently, don't trust the new one. Koi also tells you when the certificate changes after you have signed in. If you choose **Don't trust**, Koi asks again the next time you open it.

If Koi says it can't verify a certificate that is fine, check the TV's date and time first. Many boxes have the wrong date right after they start.

### Local and internet addresses

If you reach the same server at a local address at home and at an internet address elsewhere, you can enter both. After you sign in, add the other address in **Settings → Accounts → Server addresses**. Each time Koi opens, it tries the addresses from top to bottom and uses the first one that connects, without signing in again. So put the local address at the top. Select an address to move it up, move it down or remove it. Koi checks that it is the same server, and you can't add the address of a different one. All accounts on the same server share these addresses.

If you only entered an internet address and the TV is on the same local network as the server, Koi asks a few seconds after it opens whether to add the local address. Once added, it is used first, so videos don't take a detour over the internet. The window shows that address. Another device on your network could pretend to be the server, so don't add it if you aren't sure. Choose **Not now** to be asked again after a day or more, or **Don't ask again** to never be asked about this server; you can still add the address yourself under **Server addresses**. Koi doesn't ask when the settings are locked or in the [simple interface](./appearance.md#simple-interface).

If the address in use stops working, Koi tries the others and switches to one that connects. Pages open as usual, and a video that is playing goes on from where it stopped. Noticing the break and switching usually takes a few seconds, sometimes more than ten, and the video shows as buffering in the meantime. If the server loses power or its cable is unplugged, there is no response at all and it can take half a minute or more. Once the earlier address is back, Koi returns to it within a few minutes. When two servers use the same address (for example, both are `192.168.1.10` in different homes), Koi doesn't switch away from that address by itself; it chooses again when you leave Koi for a while and come back.

If you have several internet addresses, you can test their speed on this page. With two or more addresses, press **Test speed** to see the latency and speed of each. Select an address and press **Use first** to move it to the top. Or turn on **Use the fastest address**: Koi then tests the addresses in the background once a day, for about 2 seconds each, and uses the fastest one. A local address always comes first when it connects. Koi doesn't test during playback or casting.

### When the server's address changes

If your server has moved to a new domain and the old address redirects there, Koi shows both addresses. Choose **Use new address** to go on without signing in again. Until you confirm, Koi doesn't send your account's sign-in details to the new address. A redirect can be tampered with, so if you aren't sure the server has moved, choose **Not now**, and Koi asks again the next time you open it. All accounts on the same server change together.

If the old address no longer works and doesn't redirect, add the new one in **Settings → Accounts → Server addresses**.

If this server is already saved on the TV and the address you enter redirects to another host that the TV hasn't used, Koi first shows where it leads and saves it only after you confirm.

### Proxy

If the server is on the internet, a direct connection is slow and you can't install proxy software on the TV box, you can set an HTTP or SOCKS5 proxy for this server in **Settings → Accounts → Proxy**. You can also paste a whole address such as `socks5://user:password@host:port`. Browsing, images and playback all go through the proxy. Other servers, update checks and casting are not affected. When you save, Koi connects to the server through the proxy once and tells you whether it works. When you add a server, you can also set a proxy on the sign-in page, below the field where you enter the address.

- If the server also has an internet address, its local addresses don't use the proxy.
- If the proxy can't be reached, Koi doesn't fall back to a direct connection.
- If the server address starts with `http://`, the proxy can see everything sent through it. Only use a proxy you trust.
- The password is stored only on this TV and is never shown again. It is not included when you export or sync settings.

### Encrypted DNS

If the DNS your TV uses can't find the server's domain name, or gives a wrong address for it, enter the address of a service that supports DNS over HTTPS (DoH) in **Settings → Accounts → Encrypted DNS**, for example `https://cloudflare-dns.com/dns-query`. An IP address alone, such as `1.1.1.1`, also works. When you save, Koi tries it once and tells you whether it works. When you add a server, you can also set it on the sign-in page, below the field where you enter the address.

- It is used for all servers, update checks and downloads. The TV's settings and other apps are not affected. For a server that uses a proxy, the proxy still looks up the domain name.
- Names on your local network, such as `nas.local`, and names this DNS can't find are still looked up by the TV. If this DNS can't be reached, the TV takes over for a while.
- The service sees which domain names Koi connects to, but not what is sent. Koi doesn't come with any DNS service of its own.

### Custom request headers

If the reverse proxy in front of your server requires certain request headers (for example a Cloudflare Access service token), choose **Custom headers** on the sign-in page, below the field where you enter the address, and enter the name and value. You can add several. After you sign in, change them in **Settings → Accounts → Custom request headers**.

Koi sends the headers only to this server, and leaves them out when the server redirects to another host. If the server has an HTTPS address, they are never sent over HTTP. If the address on the sign-in page doesn't say `http://`, Koi also connects only over HTTPS. The values are stored on the TV, are never shown again and are not included when you export settings.

### Wake a sleeping server

If your server or NAS is usually asleep, Koi can wake it when you open the app. In **Settings → Accounts → Wake server**, enter the MAC address of the server's network adapter (you can find it in the server's network settings or in your router's device list). From then on, if the server doesn't respond when you open Koi, it shows **Waking up the server…** and connects as soon as the server responds. It waits up to 90 seconds, or you can choose **Don't wait**.

- The TV and the server must be on the same local network, and Wake-on-LAN must be turned on in the server's BIOS or system settings. Many devices only support it over a network cable.
- If the server runs in Docker, enter the MAC address of the host's network adapter, not the container's.
- All accounts on the same server share this setting. The screen saver doesn't wake the server.

## Sign in

Sign in with your username and password. On a Jellyfin server you can also use **Quick Connect**: on a phone or computer that is already signed in, open Jellyfin, go to **Quick Connect** in the user menu, and enter the code shown on the TV.

### Sign in with your phone

If you don't want to type with the remote, choose **Use your phone** on the **Connect to a server** page or on the sign-in page. Scan the QR code on the TV with a phone on the same local network (or open the address shown in a browser), and enter the server address, username and password on your phone. The TV then signs in. This works with both Jellyfin and Emby.

What you enter travels from your phone to the TV over your local network without encryption, so only do this on your own network. The web page can only be opened while the TV stays on this page, and Koi doesn't store your password. If the server uses a self-signed certificate, compare the fingerprint on the TV.

If the TV already has this server and you enter an address on your phone that it hasn't used before, the TV shows the address first and signs in only after you confirm. Anyone on the same local network can open this web page, so if you didn't enter the address yourself, choose **Don't add**. Once an address is added, this server's request headers and the sign-in details of its accounts may be sent there.

### Approve Quick Connect on another device

If the TV is already signed in to Jellyfin, it can also approve another device. Choose **Quick Connect** on that device, then enter the 6-digit code it shows in **Settings → Accounts → Approve Quick Connect** on the TV. The device then signs in to the account the TV is using now, so only approve codes shown on your own devices.
