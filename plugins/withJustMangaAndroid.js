const fs = require('fs')
const path = require('path')
const {
  withAndroidManifest,
  withAppBuildGradle,
  withDangerousMod,
  withGradleProperties,
  withMainActivity,
  withMainApplication,
} = require('expo/config-plugins')

function setProperty(properties, key, value) {
  const found = properties.find((item) => item.type === 'property' && item.key === key)
  if (found) found.value = value
  else properties.push({ type: 'property', key, value })
}

const RELEASE_SIGNING_BLOCK = `
    signingConfigs {
        debug {
            storeFile file('debug.keystore')
            storePassword 'android'
            keyAlias 'androiddebugkey'
            keyPassword 'android'
        }
        release {
            def ksPropsFile = rootProject.file('keystore.properties')
            def ksProps = new Properties()
            if (ksPropsFile.exists()) {
                ksPropsFile.withReader('UTF-8') { ksProps.load(it) }
            }
            def storePath = System.getenv('JUST_MANGA_KEYSTORE_PATH') ?: ksProps.getProperty('storeFile')
            if (storePath) {
                storeFile file(storePath)
                storePassword System.getenv('JUST_MANGA_KEYSTORE_PASSWORD') ?: ksProps.getProperty('storePassword')
                keyAlias System.getenv('JUST_MANGA_KEY_ALIAS') ?: ksProps.getProperty('keyAlias')
                keyPassword System.getenv('JUST_MANGA_KEY_PASSWORD') ?: ksProps.getProperty('keyPassword')
            }
        }
    }`

const PROGUARD_KEEP = `
# Keep Just Manga native bridge, reader ViewManager, state store, and libarchive JNI classes for R8
-keep class com.de5des.justmanga.MangaEngineModule { *; }
-keep class com.de5des.justmanga.MangaEnginePackage { *; }
-keep class com.de5des.justmanga.MangaReaderView { *; }
-keep class com.de5des.justmanga.MangaReaderViewManager { *; }
-keep class com.de5des.justmanga.MangaReaderKeyBus { *; }
-keep class com.de5des.justmanga.NativeStateStore { *; }
-keep class com.de5des.justmanga.MangaPagePipeline { *; }
-keep class com.de5des.justmanga.MangaLibraryScanner { *; }
-keep class me.zhanghai.android.libarchive.** { *; }
`

const EXTRA_DEPENDENCIES = `
    // Just Manga native engine dependencies (RAR/RAR5/7z via NDK libarchive + RecyclerView/ViewPager2)
    implementation("me.zhanghai.android.libarchive:library:1.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
`

const REQUIRED_PERMISSIONS = [
  { name: 'android.permission.MANAGE_EXTERNAL_STORAGE' },
  { name: 'android.permission.REQUEST_INSTALL_PACKAGES' },
  { name: 'android.permission.READ_EXTERNAL_STORAGE', maxSdkVersion: '32' },
]

function withJustMangaAndroid(config) {
  const androidPackage = config.android?.package || 'com.de5des.justmanga'
  const pkgRelDir = path.join(...androidPackage.split('.'))

  // 1. Copy Kotlin native engine & MangaReaderView sources + ProGuard rules
  config = withDangerousMod(config, [
    'android',
    async (modConfig) => {
      const projectRoot = modConfig.modRequest.projectRoot
      const platformRoot = modConfig.modRequest.platformProjectRoot
      const srcDir = path.join(projectRoot, 'native', 'android')
      const dstDir = path.join(platformRoot, 'app', 'src', 'main', 'java', pkgRelDir)
      fs.mkdirSync(dstDir, { recursive: true })

      for (const fileName of fs.readdirSync(srcDir)) {
        if (!fileName.endsWith('.kt')) continue
        const raw = fs.readFileSync(path.join(srcDir, fileName), 'utf8')
        const patched = raw.replace(/^package\s+[\w.]+/m, `package ${androidPackage}`)
        fs.writeFileSync(path.join(dstDir, fileName), patched, 'utf8')
      }

      const proguardPath = path.join(platformRoot, 'app', 'proguard-rules.pro')
      if (fs.existsSync(proguardPath)) {
        const cur = fs.readFileSync(proguardPath, 'utf8')
        if (!cur.includes('me.zhanghai.android.libarchive')) {
          fs.writeFileSync(proguardPath, `${cur.trimEnd()}\n${PROGUARD_KEEP}`, 'utf8')
        } else if (!cur.includes('NativeStateStore')) {
          const extraKeep = `\n-keep class com.de5des.justmanga.NativeStateStore { *; }\n-keep class com.de5des.justmanga.MangaPagePipeline { *; }\n-keep class com.de5des.justmanga.MangaLibraryScanner { *; }\n`
          fs.writeFileSync(proguardPath, `${cur.trimEnd()}${extraKeep}`, 'utf8')
        }
      }
      return modConfig
    },
  ])

  // 2. Register MangaEnginePackage & onTrimMemory memory governance in MainApplication.kt
  config = withMainApplication(config, (modConfig) => {
    let src = modConfig.modResults.contents
    if (!src.includes('MangaEnginePackage()')) {
      src = src.replace(
        /PackageList\(this\)\.packages\.apply\s*\{/,
        'PackageList(this).packages.apply {\n              add(MangaEnginePackage())'
      )
    }
    if (!src.includes('MangaPagePipeline.onTrimMemory')) {
      src = src.replace(
        /\n\}\s*$/,
        `
  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    MangaPagePipeline.onTrimMemory(level)
  }
}
`
      )
    }
    modConfig.modResults.contents = src
    return modConfig
  })

  // 3. Hook Volume Up/Down key events in MainActivity for reader hardware-key paging
  config = withMainActivity(config, (modConfig) => {
    let src = modConfig.modResults.contents
    if (!src.includes('MangaReaderKeyBus')) {
      if (!src.includes('import android.view.KeyEvent')) {
        src = src.replace(/(import android\.os\.Bundle)/, '$1\nimport android.view.KeyEvent')
      }
      src = src.replace(
        /\n\}\s*$/,
        `
  override fun dispatchKeyEvent(event: KeyEvent): Boolean {
    if (event.action == KeyEvent.ACTION_DOWN) {
      if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
        if (MangaReaderKeyBus.handleVolumeKey(event.keyCode)) {
          return true
        }
      }
    } else if (event.action == KeyEvent.ACTION_UP) {
      if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
        if (MangaReaderKeyBus.shouldConsumeVolumeUp()) {
          return true
        }
      }
    }
    return super.dispatchKeyEvent(event)
  }
}
`
      )
      modConfig.modResults.contents = src
    }
    return modConfig
  })

  // 4. Configure AndroidManifest permissions + android:largeHeap="true" for pre-decode Bitmap LRU cache
  config = withAndroidManifest(config, (modConfig) => {
    let perms = modConfig.modResults.manifest['uses-permission'] || []
    perms = perms.filter(
      (item) => item?.$?.['android:name'] !== 'android.permission.SYSTEM_ALERT_WINDOW'
    )
    for (const req of REQUIRED_PERMISSIONS) {
      const exists = perms.some((item) => item?.$?.['android:name'] === req.name)
      if (!exists) {
        const attrs = { 'android:name': req.name }
        if (req.maxSdkVersion) attrs['android:maxSdkVersion'] = req.maxSdkVersion
        perms.push({ $: attrs })
      }
    }
    modConfig.modResults.manifest['uses-permission'] = perms

    const appList = modConfig.modResults.manifest.application
    if (Array.isArray(appList) && appList[0]?.$) {
      appList[0].$['android:largeHeap'] = 'true'
    }
    return modConfig
  })

  // 5. Optimize Gradle properties: arm64-v8a only + R8 minify & resource shrinking + trim unused GIF/inspector
  config = withGradleProperties(config, (modConfig) => {
    setProperty(modConfig.modResults, 'reactNativeArchitectures', 'arm64-v8a')
    setProperty(modConfig.modResults, 'android.enableMinifyInReleaseBuilds', 'true')
    setProperty(modConfig.modResults, 'android.enableShrinkResourcesInReleaseBuilds', 'true')
    setProperty(modConfig.modResults, 'expo.gif.enabled', 'false')
    setProperty(modConfig.modResults, 'EX_DEV_CLIENT_NETWORK_INSPECTOR', 'false')
    return modConfig
  })

  // 6. Optional release signing + extra native engine dependencies + .blood input tracking
  config = withAppBuildGradle(config, (modConfig) => {
    let contents = modConfig.modResults.contents
    if (!contents.includes('JUST_MANGA_KEYSTORE_PATH')) {
      contents = contents.replace(
        /\s*signingConfigs\s*\{\s*debug\s*\{[\s\S]*?\}\s*\}/,
        RELEASE_SIGNING_BLOCK
      )
      contents = contents.replace(
        /(buildTypes\s*\{[\s\S]*?release\s*\{[\s\S]*?)signingConfig\s+signingConfigs\.debug/,
        '$1signingConfig (signingConfigs.release.storeFile != null ? signingConfigs.release : signingConfigs.debug)'
      )
    }
    if (!contents.includes('me.zhanghai.android.libarchive:library')) {
      contents = contents.replace(
        /dependencies\s*\{/,
        `dependencies {\n${EXTRA_DEPENDENCIES}`
      )
    }
    if (!contents.includes('bloodSourceInputs')) {
      contents = `${contents.trimEnd()}

// Track Blood source files so createBundleReleaseJsAndAssets never serves a stale source.hash
tasks.matching { it.name == 'createBundleReleaseJsAndAssets' }.configureEach { task ->
    def bloodSourceInputs = fileTree(dir: file('../../src'), includes: ['**/*.blood'])
    def nativeBloodInputs = fileTree(dir: file('../../node_modules/blood-native/blood'), includes: ['**/*.blood'])
    task.inputs.files(bloodSourceInputs, nativeBloodInputs)
}
`
    }
    modConfig.modResults.contents = contents
    return modConfig
  })

  return config
}

module.exports = withJustMangaAndroid
