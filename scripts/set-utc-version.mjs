#!/usr/bin/env node
import fs from 'fs'
import path from 'path'
import { fileURLToPath } from 'url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const appRoot = path.resolve(__dirname, '..')

const now = new Date()
const pad = (n) => String(n).padStart(2, '0')
const verName = `${now.getUTCFullYear()}.${pad(now.getUTCMonth() + 1)}.${pad(now.getUTCDate())}-${pad(now.getUTCHours())}${pad(now.getUTCMinutes())}Z`
const verCode = Math.floor(
  Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate(), now.getUTCHours(), now.getUTCMinutes()) / 60000
)

const appJsonPath = path.join(appRoot, 'app.json')
const appJson = JSON.parse(fs.readFileSync(appJsonPath, 'utf8'))
appJson.expo.version = verName
appJson.expo.android.versionCode = verCode
fs.writeFileSync(appJsonPath, `${JSON.stringify(appJson, null, 2)}\n`, 'utf8')

const pkgPath = path.join(appRoot, 'package.json')
const pkg = JSON.parse(fs.readFileSync(pkgPath, 'utf8'))
pkg.version = verName.toLowerCase()
fs.writeFileSync(pkgPath, `${JSON.stringify(pkg, null, 2)}\n`, 'utf8')

const modelsPath = path.join(appRoot, 'src', 'models.blood')
let models = fs.readFileSync(modelsPath, 'utf8')
models = models.replace(/pub const APP_VERSION: str = "[^"]+"/, `pub const APP_VERSION: str = "${verName}"`)
models = models.replace(/pub const APP_VERSION_CODE: u64 = \d+/, `pub const APP_VERSION_CODE: u64 = ${verCode}`)
fs.writeFileSync(modelsPath, models, 'utf8')

const gradlePath = path.join(appRoot, 'android', 'app', 'build.gradle')
if (fs.existsSync(gradlePath)) {
  let gradle = fs.readFileSync(gradlePath, 'utf8')
  gradle = gradle.replace(/versionCode\s+\d+/, `versionCode ${verCode}`)
  gradle = gradle.replace(/versionName\s+"[^"]+"/, `versionName "${verName}"`)
  fs.writeFileSync(gradlePath, gradle, 'utf8')
}

console.log(`Synced version -> ${verName} (versionCode=${verCode})`)
