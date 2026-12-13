# SmartFiles AI v2.0.0 — Update Guide

## নতুন কী কী যুক্ত করা হয়েছে (What's New in v2.0.0)
1. **AMOLED Dark Mode Home UI**: আপনার আপলোড করা স্ক্রিনশটের মতো পিওর ব্ল্যাক হোমপেজ — Categories, Recent Files (থাম্বনেইল সহ), Favourites, Storage (Internal + External USB OTG + Cloud Drives + Network), Utilities এবং নিচে Search + AI Chat + Upload + Mic বার।
2. **Real File Thumbnails**: ছবি, ভিডিও, APK আইকন, PDF প্রথম পেজ এবং অডিওর Album Art থাম্বনেইল দেখা যাবে।
3. **External USB OTG Fix**: `StorageManager` + `/storage` মাউন্ট স্ক্যান + লাইভ USB `BroadcastReceiver` + `Mount USB` (SAF) বাটন যুক্ত করা হয়েছে।
4. **Share, Copy, Move, Paste**: সিঙ্গেল বা মাল্টি-সিলেক্ট করে Share, Copy, Move ও যেকোনো ফোল্ডারে Paste করা যাবে।
5. **Custom Folder One-Click Smart Sort**: `Change` বাটন দিয়ে যেকোনো ফোল্ডার সিলেক্ট করে One-Click Smart Sort এবং Undo করা যাবে।
6. **File Back Button, Rename, New Folder, Properties & Details**: ব্যাক বাটন (অ্যাপ + ফোন ব্যাক জেসচার), রিনেম, নিউ ফোল্ডার এবং সম্পূর্ণ File Properties (Size, Path, Resolution, Modified Date, Permissions, SHA-256)।
7. **ZIP Extract & Compress**: যেকোনো `.zip` ফাইল এক্সট্রাক্ট এবং ফাইল/ফোল্ডার ZIP করার অপশন।
8. **AI Assistant (Chat + Suggestions + Upload Similar Search)**: চ্যাট ও সাজেশন (ঐচ্ছিক Gemini API Key সহ + সম্পূর্ণ অফলাইন মোড), এবং ছবি/ফাইল আপলোড করে সিমিলার ফাইল ও ফটো খোঁজার বাটন।
9. **App Info & In-App Update**: ভার্সন ডিটেইলস, ক্যাশ ক্লিয়ার এবং GitHub Releases বা Local APK থেকে অ্যাপ আপডেট করার অপশন।

## কীভাবে আপডেট APK বানাবেন
1. `SmartFilesAI_Android_Project_v2.zip` আনজিপ করুন।
2. আপনার পুরনো GitHub রিপোজিটরির ফাইলগুলো এই নতুন ফাইলগুলো দিয়ে রিপ্লেস করুন (অথবা Android Studio-তে ওপেন করে **Build APK** দিন)।
3. GitHub **Actions** থেকে **`SmartFilesAI-v2.0-APK`** ডাউনলোড করে আগের অ্যাপটির উপরেই সরাসরি ইনস্টল (Update) করে নিন — `versionCode = 2` ও `applicationId = com.smartfiles.ai` এক থাকায় এটি সরাসরি আপডেট হবে!
