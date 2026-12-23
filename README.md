# SoundDeck v0.17.1

原生 Android 耳機控制專案，使用 Kotlin、Jetpack Compose 與 Material 3，控制目標為 Sony WF-1000XM5。這是非官方專案，與 Sony 無隸屬關係。App 沒有帳號或網路權限，不需要 Root 或無障礙服務。

## 功能與邊界

- Sony MDR v2 控制：已配對記錄的 BLE GATT／RFCOMM 選路、型號與能力檢查；各入口共用同一 Repository、Controller 與 Session。
- 「設定 → 耳機觸控」可分別選左右耳配置，並調整耳機回報可編輯的輕按降噪切換組合與連續點按音量功能。固定連點手勢顯示目前用途。雙擊、三擊的 Quick Access 服務指派由 Sony App 管理。
- ANC／Ambient／Off、環境聲音 1–20、App 內聚焦人聲、EQ 預設與受支援的六段自訂、DSEE。控制選項依耳機能力與有效回報啟用。
- 「聆聽 → Speak-to-Chat」提供開關、自動／高／低偵測靈敏度，以及停止說話後約 5／15／30 秒或不自動結束。「音效」頁提供五段直向 EQ、下方獨立的水平 Clear Bass 與 DSEE。400 Hz、1 kHz、2.5 kHz、6.3 kHz、16 kHz 在一般手機寬度均勻並排；極窄視窗或大字體時換列，保持至少 48dp 觸控範圍，無須橫向捲動。增益支援正負號、零點參考線、整數刻度、無障礙與鍵盤操作；目前值與耳機已確認值分別顯示。
- 手動 EQ 可在手機儲存最多五個命名方案。點按套用，長按重新命名。按鈕顯示目前套用的方案名稱，調整頻段或 Clear Bass 會直接更新該方案。固定預設的滑桿反灰鎖定，自訂 1／2 可各自調整。
- 自訂 EQ 每 150ms 合併最新目標，逐筆寫入並回讀確認；拖曳結束後自動送出最後值。確認期間可繼續調整頻段，其他設定暫停；失敗時保留耳機回報值，斷線後不重送未確認的目標，重連時重新讀取狀態。
- 左耳／充電盒／右耳電量、4×3 Widget、Quick Settings Tile 與前景服務狀態通知。Widget 提供三模式、十個環境聲音刻度及 EQ 切換；通知顯示模式與電量。
- 寫入後回讀相符才顯示成功；ACK 只代表封包收到。未知格式、逾時或不符回讀不會被當作成功，不盲目重送寫入。
- App 前景開啟及藍牙恢復時可嘗試重連已成功的裝置／通道；沒有開機自啟動或背景無限重試。

**v0.17.1 尚待實體 WF-1000XM5 驗收。** 實際無線寫入、耳機手勢、語音觸發與結束時間、LE Audio／LC3 音訊並行、Sound Connect 共存及 OEM 背景限制均待確認。

雙耳與充電盒分別計算電量回報時效，三分鐘未更新即清除即時值，控制斷線也會清除。Launcher 可能保留程序結束前的 Widget 畫面，操作時仍需檢查連線。Widget 最小宣告為 250×180dp；較矮尺寸與十等分刻度的觸控空間受 Launcher 限制。

配戴控制、多點管理、自適應聲音、音質模式、韌體更新、雲端／帳號與其他耳機型號尚未實作或啟用。

## 電量分析與進階連線資訊（開發版）

在「設定 → 電量分析」選擇最近 24 小時、7 天或 30 天。點選曲線查看該次回報的時間、電量與充電狀態，點選圖例可單獨查看重疊的曲線。歷史依配對記錄儲存在 App 私有 SQLite，重開 App 後仍可查閱。「清除電量歷史」須再次確認，範圍為該配對記錄的所有電量樣本。

- 左右耳各自計算「觀察到的電量下降總百分點 ÷ 有效放電總小時」，包含電量持平的有效觀察時間。相鄰回報須在同一次控制連線內，間隔最多三分鐘，兩端均須有有效電量且明確未充電。充電、已充滿、未知、回升、斷線與時間不連續的區段均排除。
- 所選期間內，各耳至少須累積十分鐘有效觀察與兩次電量下降。剩餘時間以該耳目前有效放電電量除以平均速率，兩耳耗電差異以每小時相差幾個百分點表示。無法估算時顯示「資料不足」。
- 耳機與充電盒可各自設定 5% 至 30% 的門檻，預設關閉。耳機任一側明確未充電且達門檻即提醒一次，兩耳皆回報高於門檻後才重新啟用下一次提醒。充電盒獨立判斷。通知關閉時可由頁面進入系統通知設定。

「設定 → 進階連線資訊」將資料來源分開顯示。

| 來源 | 顯示內容 |
| --- | --- |
| 耳機 MDR 回報 | 型號、韌體與 Codec（可辨識 SBC、AAC、LDAC、LC3）。 |
| Android 音訊 | A2DP、LE Audio 的系統連線快照與時間。比對配對位址或有效的 LE 群組，其他裝置的連線不能證明所選耳機已連線。快照只描述 Profile 連線。 |
| App 控制實測 | 已驗證的 BLE GATT／RFCOMM 通道、從控制通道建立起算的持續時間，以及本次 Session 成功 MDR 請求的平均往返毫秒數與筆數。 |

此版本的公開介面無法可靠讀到所選耳機當下協商的取樣率、位元深度、聲道及實際傳輸位元率，畫面顯示「無法取得」。控制命令計時涵蓋 App 送出請求至取得 ACK 與所需回覆，音訊播放延遲沒有量測來源。

連線紀錄顯示最近 30 天可觀察到的控制連線、斷線、重連，以及 App 程序執行時 Android 對同一配對位址送出的音訊連線事件。程序停止期間的事件不會補造。電量採既有 Session 回報，開啟圖表不會額外向耳機查詢。本次開發與驗收結果見[專案開發日誌](docs/DEVELOPMENT_LOG.md)。

## 環境需求

- JDK 17 或 21；本機建置驗證使用 JDK 21。Gradle 由 Wrapper 下載，無須另外安裝。
- Android SDK Command-line Tools、Platform Tools、Android SDK Platform 36、Build Tools 36.0.0。
- Windows 建議 PowerShell 7；Android Studio 可選。其他系統可直接使用 `./gradlew`，尚未在此版本驗證。
- 首次建置需要連網下載 Gradle 與 Google Maven／Maven Central 依賴；不需要私人套件庫、Token 或原開發環境。

固定版本：Gradle 9.5.0（Wrapper 含 SHA-256）、AGP 9.2.1、Compose compiler plugin 2.3.20、Compose BOM 2026.04.01；compile／target SDK 36、min SDK 26。詳細依賴見建置檔。

從 [Android 官方工具頁](https://developer.android.com/studio#command-tools) 取得 SDK Command-line Tools，將其 `bin` 與 SDK `platform-tools` 加入目前工作階段 PATH，再用 SDK Manager 安裝：

```powershell
sdkmanager --licenses
sdkmanager 'platform-tools' 'platforms;android-36' 'build-tools;36.0.0'
```

設定目前工作階段的環境變數，路徑換成自己的安裝位置：

```powershell
$env:JAVA_HOME = '<JDK 安裝目錄>'
$env:ANDROID_HOME = '<Android SDK 安裝目錄>'
$env:PATH = "$env:JAVA_HOME/bin;$env:ANDROID_HOME/platform-tools;$env:PATH"
./tools/build.ps1 -Tasks @(':app:testDebugUnitTest', ':app:lintDebug', ':app:assembleDebug', ':app:assembleDebugAndroidTest')
```

也可在 Android Studio 設定 SDK，或使用不提交的 `local.properties` 指定 `sdk.dir`。直接建置：Windows 為 `./gradlew.bat :app:assembleDebug`，其他系統為 `./gradlew :app:assembleDebug`。

`tools/build.ps1` 使用從專案位置推導的 `.ipc`，處理已觀察到的 Windows JDK Unix-domain socket 問題；只設定建置程序的 Java 選項並於結束後恢復。不修改全域 TEMP／TMP、hosts 或 JDK。

輸出：

- App：`app/build/outputs/apk/debug/app-debug.apk`
- Android 測試 APK：`app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`
- JVM 測試與 Lint 報告：`app/build/reports/`

首次 Debug 建置會以 JDK `keytool` 在 `.local/debug.keystore` **產生自己的開發金鑰**，既有金鑰不會被覆寫。此目錄由建置建立，不需從他人取得。`android` 密碼是 Debug 開發用途的公開預設值，不能作為正式發行金鑰。不同開發者產生的 APK 簽章不同，不能覆蓋安裝原簽章版本；請使用獨立測試裝置／模擬器。

Release 建置使用同一個既有開發憑證，保留本機交付版的安裝簽章；APK 為 Release variant、不可偵錯，但仍屬開發憑證簽署。發布前必須已有 `.local/debug.keystore`，不會為 Release 另建或替換金鑰：

```powershell
./tools/build.ps1 -Tasks @(':app:testDebugUnitTest', ':app:lintDebug', ':app:assembleDebug', ':app:assembleDebugAndroidTest', ':app:lintRelease', ':app:assembleRelease')
```

Release APK 位於 `app/build/outputs/apk/release/app-release.apk`。發布時遞增 `versionCode`／`versionName`，建立新的 `v<versionName>` 標籤與 GitHub Release，附上命名 APK、SHA-256 及驗證範圍，不覆寫歷史標籤或附件；憑證不提交。

## 可選：模擬器測試

另安裝 `emulator` 與 `system-images;android-36;google_apis;x86_64`（需硬體虛擬化支援及足夠磁碟空間）。以下工具建立專案專用 AVD，資料放在忽略的 `.local`，預設從 `ANDROID_HOME` 取得映像；不需還原任何封存：

```powershell
sdkmanager 'emulator' 'system-images;android-36;google_apis;x86_64'
./tools/start-emulator.ps1
# 等待 emulator-5582 完成開機（adb shell getprop sys.boot_completed 回報 1）
./tools/test-emulator.ps1 -Serial emulator-5582 -SkipBuild
adb -s emulator-5582 emu kill
```

`test-emulator.ps1` 會安裝 App／測試 APK 並執行 instrumentation，只接受模擬器序號。額外的 `verify-ui-smoke.ps1`、`verify-launcher.py` 僅適用專案專用 `SoundDeck_Api36`／`emulator-5582`；後者需要 Python 3.9+（標準函式庫即可）。這些工具操作測試 Launcher／顯示設定並寫入本機證據；不可用於個人日用裝置。模擬測試不代表真實藍牙或耳機驗收。

## 專案結構與版本

- `app/src/main`：正式 Android 程式、資源與第三方告知。
- `app/src/test`、`app/src/androidTest`：JVM 與 Android 測試；synthetic 測試程式不納入正式 App。
- `gradle/wrapper`、根目錄建置檔：重新建置入口；`gradle/licenses` 保留 Gradle 告知。
- `tools`：建置與可選的專用模擬器驗證工具。
- `docs`：[協定](docs/PROTOCOL.md)、[LE Audio 邊界](docs/LE_AUDIO.md)、[實機清單](docs/DEVICE_TEST.md)、[驗證範圍](docs/VALIDATION.md)、[授權](docs/LICENSING.md)。

本機版本為 `v0.17.1`（versionCode 20）。交付檔為 `deliverables/SoundDeck-0.17.1-release.apk` 及同名 `.sha256`，沿用既有開發憑證。已發布版本見 [GitHub Releases](https://github.com/Yang-Li-Lun/SoundDeck/releases)。Git 僅包含公開來源；SDK、快取、`.local`、參考來源副本、診斷／歷史測試紀錄及 `deliverables` 均不提交。重新建置的金鑰、環境與時間不同，APK 不保證逐位元組相同。驗證結果見 [驗證範圍](docs/VALIDATION.md)。

## 授權

專案自身尚未指定開源授權；公開可見不等同授予重用或散布權利。未替專案選定 LICENSE。第三方程式與工具仍受各自授權約束，見 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 及 [授權說明](docs/LICENSING.md)。Sony 與產品名稱屬各自權利人。
