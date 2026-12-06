# StreamBox — Offline Wireless Video Network App (Android)

**StreamBox** একটি সম্পূর্ণ অফলাইন Android ভিডিও নেটওয়ার্ক অ্যাপ। একটি Android ফোনে এই অ্যাপ চালু করলে আশপাশের অন্য যেকোনো ফোন কোনো **Mobile Data বা Internet ছাড়াই** ব্রাউজারে YouTube-স্টাইল ডার্ক-মোড ওয়েবসাইট খুলে ভিডিও দেখতে পারবে। অন্য ফোনে কোনো অ্যাপ ইনস্টল করতে হবে না।

---

## প্রধান ফিচারসমূহ

1. **Built-in Wireless Network (Root ছাড়াই)**:
   - **Local-Only Hotspot** (`WifiManager.startLocalOnlyHotspot` — Android 8+)
   - **Wi-Fi Direct Group** (`WifiP2pManager.createGroup` — Android 8–16 fallback)
   - **Current Wi-Fi / Portable Hotspot LAN** (যদি আগে থেকেই Wi-Fi বা Hotspot চালু থাকে)
2. **সম্পূর্ণ Offline Local HTTP Server (`0.0.0.0:8080`)**:
   - **HTTP Range Request (`206 Partial Content`)** সাপোর্ট — ভিডিও ডাউনলোড ছাড়াই ব্রাউজারে সাথে সাথে চালু ও সামনে-পিছনে Seek করা যায়।
   - স্ট্যাটিক HTML, CSS, JavaScript এবং Thumbnail লোকাল অ্যাপ স্টোরেজ থেকেই সার্ভ হয়।
3. **Responsive Offline Video Website (`assets/web/`)**:
   - ডার্ক-মোড YouTube-এর মতো Grid লেআউট, Search Bar, Category Filter, Recently Added, Popular Videos এবং বিল্ট-ইন HTML5 Player (Playback Speed সহ)।
4. **Admin Dashboard & Video Upload**:
   - Start/Stop Network, Connected Devices তালিকা, Storage Usage, Upload/Edit/Delete Video, QR Code (Wi-Fi Join QR + Website QR)।
   - **Android Storage Access Framework (SAF)** ও **Photo Picker** দিয়ে নিরাপদ ভিডিও/থাম্বনেইল ইমপোর্ট (অপ্রয়োজনীয় broad storage permission ছাড়াই)।
5. **Automatic New Device Notification**:
   - নতুন কোনো ডিভাইস যুক্ত হলে অ্যাডমিন ফোনে একবারই (অপ্রয়োজনীয় রিপিট ছাড়া) নোটিফিকেশন আসে এবং ওয়েবসাইট লিংক দেখায়।
6. **নিরাপত্তা (Security)**:
   - প্রথমবার চালুর সময় Admin Username ও Password সেট করা হয় (**PBKDF2WithHmacSHA256 + Salt** দিয়ে সুরক্ষিত)।
   - Guest ব্যবহারকারীরা লগইন ছাড়াই শুধু ভিডিও দেখতে পারবে (Read-only)।
   - Admin API-তে Bearer Token সেশন, Path Traversal সুরক্ষা, File Type ও Size Limit যাচাইকরণ।

---

## সহজ বাংলায় ব্যবহার নির্দেশিকা (Android ফোনের জন্য)

1. প্রথমবার অ্যাপ খুলে আপনার পছন্দমতো **Admin Username** ও **Password** সেট করুন।
2. **Videos** ট্যাবে গিয়ে `+` বাটনে চাপ দিন, ফোন থেকে ভিডিও নির্বাচন করুন এবং Title, Category, Description দিয়ে সেভ করুন।
3. **Dashboard** ট্যাবে গিয়ে নেটওয়ার্ক মোড (**Local-Only Hotspot** অথবা **Wi-Fi Direct Group**) বেছে **Start Network** চাপুন এবং প্রয়োজনীয় Nearby Wi-Fi / Location / Notification অনুমতি দিন।
4. স্ক্রিনে দেখানো **Wi-Fi Name (SSID)**, **Password** অথবা **Network ট্যাবের QR Code** দিয়ে অন্য ফোনটি কানেক্ট করুন।
5. অন্য ফোনের Chrome/Browser-এ স্ক্রিনে দেখানো লিংক (যেমন `http://192.168.43.1:8080` বা `http://srs.local:8080`) অথবা Website QR স্ক্যান করে ওপেন করুন।

---

## Android-এর বাস্তব নেটওয়ার্ক সীমাবদ্ধতা (স্বচ্ছ তথ্য)

- **Port 80 vs 8080**: Root ছাড়া Android-এ 1024-এর নিচের পোর্ট (যেমন port 80) বাইন্ড করা যায় না, তাই সার্ভার `8080` পোর্টে চলে।
- **Local-Only Hotspot-এ ইন্টারনেট থাকে না**: Android নিরাপত্তা নীতি অনুযায়ী Local-Only Hotspot-এ Mobile Data শেয়ার হয় না এবং সিস্টেম নিজেই একটি SSID ও পাসওয়ার্ড তৈরি করে দেয়।
- **DNS (`srs.local` vs `srs.srs`)**: Root বা VPN ছাড়া সাধারণ অ্যাপ সিস্টেম DNS (port 53) হাইজ্যাক করে `.srs` ডোমেইন চালাতে পারে না। তাই StreamBox-এ **mDNS (`http://srs.local:8080`)**, সরাসরি **IP লিংক (`http://192.168.x.x:8080`)** এবং **QR Code** রাখা হয়েছে যাতে সব ফোনেই ১০০% কাজ করে।
- **Captive Portal**: অনেক ব্র্যান্ডের Android ফোনে (OEM) অটো-পপআপ Captive Portal সিস্টেম ফার্মওয়্যার নিয়ন্ত্রণ করে; তাই QR Code ও সরাসরি লিংকই সবচেয়ে নির্ভরযোগ্য উপায়।
- **Client Isolation**: পাবলিক রাউটারে Client Isolation চালু থাকলে রাউটার ব্যবহার না করে **Local-Only Hotspot** বা **Wi-Fi Direct** ব্যবহার করুন।

---

## APK Build নির্দেশনা

1. **AI Studio থেকে সরাসরি APK ডাউনলোড**:
   - উপরের মেনু বা Settings থেকে **Export / Build APK** অপশন ব্যবহার করে সরাসরি আপনার Android ফোনে ইনস্টলযোগ্য `.apk` ফাইল তৈরি ও ডাউনলোড করুন।
2. **Android Studio (PC) থেকে Build**:
   - প্রজেক্টটি ZIP হিসেবে এক্সপোর্ট করে Android Studio-তে খুলুন।
   - `Build > Build Bundle(s) / APK(s) > Build APK(s)` ক্লিক করুন।
   - তৈরি হওয়া `app-debug.apk` বা `app-release.apk` ফোনে কপি করে ইনস্টল করুন।
