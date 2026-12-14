# CricBid Offline — development prototype

## Build on Windows
1. Install Android Studio and Android SDK Platform 35. Use JDK 17 (Android Studio embedded JDK is suitable if compatible with Gradle 8.9).
2. Extract this ZIP. Open the CricBidOffline folder in Android Studio. The project uses Android Gradle Plugin 8.7.3 and Kotlin 2.0.21. Internet is required for the first build to download dependencies, not for playing.
3. This archive does not include a Gradle wrapper binary. Install Gradle 8.9 from gradle.org, add its bin folder to PATH, and run `gradle wrapper --gradle-version 8.9` in the project folder. Then run `gradlew.bat assembleDebug` (PowerShell: `.\gradlew.bat assembleDebug`). Alternatively configure Android Studio to use your local Gradle 8.9 distribution and use Build > Build APK(s).
4. APK: `app/build/outputs/apk/debug/app-debug.apk`. Transfer it to every phone and allow installation from the relevant file manager. Android 8+ required.

## Play
- Pair each client with the host in Android Bluetooth Settings. No Wi-Fi, hotspot or mobile data needed. Keep Bluetooth enabled. Grant Nearby Devices permissions on Android 12+.
- Host creates room, selects team, purse and timer. Clients choose Join, enter the same code, select an unused team and choose the paired host phone. Host can bid too.
- Start once everyone has joined. First bid is base price; subsequent increments are 10, 25 or 50 lakh based on current price. Pass is final for that player. Host can pause, resume or close bidding. Unsold players can be retried at the end.
- Host saves state locally; resume opens a paused room. Clients must reconnect manually. Keep app foregrounded; there is no background service.

## Validation checklist (not executed)
- Build and install on two real phones, disable all networking except Bluetooth, pair, join, bid, pass, sell, check purse and squads.
- Test wrong room code, duplicate team, simultaneous bids, disconnect/reconnect, host resume and unsold retry.
- Increase to 4, 6, 8 and 10 phones. Bluetooth controller limits vary; 9 simultaneous clients may not work. No mesh fallback is implemented.

## Scope and limitations
This is an uncompiled development prototype, not a production APK. Native Kotlin Android Views and JSON/SharedPreferences are used instead of Compose and Room to minimize dependencies. Player pool contains real names plus fictional academy players; prices and roles are illustrative, not current IPL statistics. No licensed photographs, franchise logos, mini-auction retentions, AI teams, automatic reconnect, custom player editor, animated player cards, or host migration. Quick mode selects 30 players. Custom mode changes purse/timer only. Host is trusted; room code is not strong authentication. No overseas limit or minimum squad rule. UI refreshes on each host tick. Test before relying on it.
