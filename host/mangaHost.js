import { Linking, NativeModules, Platform } from 'react-native'
import { Directory, File, Paths } from 'expo-file-system'

const nativeEngine = NativeModules.MangaEngine

const GITHUB_REPO = 'DE5DES/just-manga'
const RELEASES_LATEST_WEB = `https://github.com/${GITHUB_REPO}/releases/latest`
const RELEASES_LATEST_API = `https://api.github.com/repos/${GITHUB_REPO}/releases/latest`
const BGM_SEARCH_API = 'https://api.bgm.tv/v0/search/subjects?limit=8'
const BGM_SUBJECT_API = 'https://api.bgm.tv/v0/subjects'
const BGM_USER_AGENT = 'DE5DES/just-manga (https://github.com/DE5DES/just-manga)'

async function fetchWithTimeout(url, options, timeoutMs = 9000) {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeoutMs)
  try {
    return await fetch(url, { ...options, signal: controller.signal })
  } finally {
    clearTimeout(timer)
  }
}

function normalizeTitleKey(s) {
  return String(s || '')
    .toLowerCase()
    .replace(/[\s!！?？:：·\-—_()（）\[\]【】《》「」『』.,。，、~～]/g, '')
}

function cleanKeyword(raw) {
  return String(raw || '')
    .replace(/\[[^\]]*\]/g, ' ')
    .replace(/【[^】]*】/g, ' ')
    .replace(/\([^)]*\)/g, ' ')
    .replace(/（[^）]*）/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
}

function cleanAuthorText(raw) {
  return String(raw || '')
    .replace(/[\u20DD\u20DE\uFE0F]/g, '')
    .replace(/\s+/g, ' ')
    .trim()
}

function cleanSummaryText(raw) {
  return String(raw || '')
    .replace(/\r\n/g, '\n')
    .replace(/^[\s\u3000]+/gm, '')
    .replace(/\n{3,}/g, '\n\n')
    .trim()
}

function extractAuthorFromInfobox(infobox) {
  if (!Array.isArray(infobox)) return ''
  const preferred = ['作者', '作画', '原作']
  for (const key of preferred) {
    const row = infobox.find((item) => item && item.key === key)
    if (!row) continue
    if (typeof row.value === 'string' && row.value.trim()) {
      return cleanAuthorText(row.value)
    }
    if (Array.isArray(row.value)) {
      const names = row.value
        .map((v) => (typeof v === 'string' ? v : v && typeof v.v === 'string' ? v.v : ''))
        .map((s) => cleanAuthorText(s))
        .filter(Boolean)
      if (names.length > 0) return names.join(' / ')
    }
  }
  return ''
}

function extractGenresFromTags(tags, metaTags, author, title, rawTitle) {
  const skip = new Set([
    '漫画', '漫畫', '日本漫画', '日本漫畫', '漫画系列', '漫畫系列',
    '单行本', '單行本', '全一卷', '已完结', '连载中', '日本', '原创', '原創',
    '讲谈社', '講談社', '集英社', '小学馆', '小學館', '角川', '白泉社', '秋田书店',
    '一迅社', '双叶社', '芳文社', '竹书房', '月刊comic',
  ])
  const authorLower = String(author || '').toLowerCase()
  const titleNorm = normalizeTitleKey(title)
  const rawNorm = normalizeTitleKey(rawTitle)
  const picked = []

  const tryAdd = (nameRaw) => {
    const name = String(nameRaw || '').trim()
    if (!name || name.length > 10) return
    if (/^\d{4}$/.test(name)) return
    const nl = name.toLowerCase()
    if (skip.has(name) || skip.has(nl)) return
    if (nl.includes('月刊') || nl.includes('周刊') || nl.includes('週刊') || nl.includes('comic')) return
    if (authorLower && (authorLower.includes(nl) || nl.includes(authorLower))) return
    const nn = normalizeTitleKey(name)
    if (nn && (nn === titleNorm || nn === rawNorm)) return
    if (!picked.includes(name)) picked.push(name)
  }

  if (Array.isArray(tags)) {
    for (const t of tags) {
      tryAdd(t && typeof t.name === 'string' ? t.name : '')
      if (picked.length >= 4) break
    }
  }
  if (picked.length < 3 && Array.isArray(metaTags)) {
    for (const mt of metaTags) {
      tryAdd(mt)
      if (picked.length >= 4) break
    }
  }
  return picked.join(', ')
}

function scoreCandidate(item, rawQuery, cleanQuery) {
  let score = 0
  if (item.series === true) score += 120
  const cn = String(item.name_cn || '').trim()
  const jp = String(item.name || '').trim()
  const qNorm = normalizeTitleKey(cleanQuery || rawQuery)
  const cnNorm = normalizeTitleKey(cn)
  const jpNorm = normalizeTitleKey(jp)
  if (qNorm && (cnNorm === qNorm || jpNorm === qNorm)) score += 100
  else if (qNorm && (cnNorm.includes(qNorm) || jpNorm.includes(qNorm))) score += 40
  if (/\(\d+\)|（\d+）|第\d+卷/.test(cn) || /\(\d+\)/.test(jp)) score -= 60
  if (typeof item.summary === 'string' && item.summary.trim().length > 20) score += 15
  if (item.images && (item.images.large || item.images.medium)) score += 10
  return score
}

async function cacheBangumiCover(bangumiId, coverUrl) {
  if (!coverUrl) return ''
  if (Platform.OS === 'web') return coverUrl
  try {
    const dir = new Directory(Paths.document, 'bgm_covers')
    if (!dir.exists) dir.create()
    const target = new File(dir, `bgm_${bangumiId}.jpg`)
    if (target.exists && target.size > 0) return target.uri
    const res = await fetchWithTimeout(coverUrl, { headers: { 'User-Agent': BGM_USER_AGENT } }, 10000)
    if (!res.ok) return coverUrl
    const buf = await res.arrayBuffer()
    if (buf.byteLength <= 0) return coverUrl
    target.write(new Uint8Array(buf))
    return target.uri
  } catch {
    return coverUrl
  }
}

function parseVersionNumber(raw) {
  const s = String(raw || '').trim().replace(/^v/i, '')
  const cal = s.match(/^(\d{4})\.(\d{2})\.(\d{2})-(\d{2})(\d{2})Z$/i)
  if (cal) {
    const utcMs = Date.UTC(Number(cal[1]), Number(cal[2]) - 1, Number(cal[3]), Number(cal[4]), Number(cal[5]))
    return Math.floor(utcMs / 60000)
  }
  const sem = s.match(/^(\d+)\.(\d+)\.(\d+)/)
  if (sem) {
    return Number(sem[1]) * 10000 + Number(sem[2]) * 100 + Number(sem[3])
  }
  return 0
}

function buildReleaseFromTag(rawTag) {
  const tag = String(rawTag || '').trim()
  const versionName = tag.replace(/^v/i, '')
  const versionCode = parseVersionNumber(versionName)
  if (!tag || !versionName || versionCode <= 0) return null
  return {
    versionCode,
    versionName,
    notes: '',
    releaseUrl: `https://github.com/${GITHUB_REPO}/releases/tag/${tag}`,
    apkUrl: `https://github.com/${GITHUB_REPO}/releases/download/${tag}/JustManga-${versionName}-arm64-v8a.apk`,
  }
}

async function fetchLatestReleaseInfo() {
  let tagFromWeb = ''
  try {
    const webRes = await fetchWithTimeout(RELEASES_LATEST_WEB, { method: 'GET', redirect: 'follow' }, 7000)
    const finalUrl = String(webRes.url || '')
    const m = finalUrl.match(/\/releases\/tag\/([^/?#]+)/i)
    if (m && m[1]) {
      tagFromWeb = decodeURIComponent(m[1])
    }
  } catch {
    // Fall through to GitHub API
  }

  try {
    const apiRes = await fetchWithTimeout(
      RELEASES_LATEST_API,
      { headers: { Accept: 'application/vnd.github+json', 'User-Agent': BGM_USER_AGENT } },
      7000
    )
    if (apiRes.ok) {
      const data = await apiRes.json()
      const base = buildReleaseFromTag(data?.tag_name || tagFromWeb)
      if (base) {
        const assets = Array.isArray(data?.assets) ? data.assets : []
        const apkAsset =
          assets.find(
            (a) => a && typeof a.name === 'string' && /arm64-v8a\.apk$/i.test(a.name) && typeof a.browser_download_url === 'string'
          ) ||
          assets.find(
            (a) => a && typeof a.name === 'string' && /\.apk$/i.test(a.name) && typeof a.browser_download_url === 'string'
          )
        return {
          found: true,
          versionCode: base.versionCode,
          versionName: base.versionName,
          notes: typeof data?.body === 'string' ? data.body.trim().slice(0, 420) : '',
          releaseUrl: typeof data?.html_url === 'string' && data.html_url ? data.html_url : base.releaseUrl,
          apkUrl: apkAsset ? apkAsset.browser_download_url : base.apkUrl,
        }
      }
    }
  } catch {
    // Ignore API error if web redirect succeeded
  }

  if (tagFromWeb) {
    const base = buildReleaseFromTag(tagFromWeb)
    if (base) return { found: true, ...base }
  }
  return { found: false, versionCode: 0, versionName: '', notes: '', releaseUrl: '', apkUrl: '' }
}

export function registerMangaHost(services) {
  services.add('manga', {
    async ping() {
      if (Platform.OS !== 'android' || !nativeEngine?.ping) {
        return JSON.stringify({
          nativeOk: false,
          platform: Platform.OS,
          apiLevel: 0,
          abi: 'web',
          model: 'Browser Preview',
          hasAllFilesAccess: false,
          maxHeapMb: 0,
          defaultLibraryDir: '/storage/emulated/0/Just Manga',
        })
      }
      return await nativeEngine.ping()
    },

    async getStorageStatus() {
      if (Platform.OS !== 'android' || !nativeEngine?.getStorageStatus) {
        return JSON.stringify({
          hasAllFilesAccess: false,
          defaultLibraryDir: '/storage/emulated/0/Just Manga',
        })
      }
      return await nativeEngine.getStorageStatus()
    },

    async requestAllFilesAccess() {
      if (Platform.OS !== 'android' || !nativeEngine?.requestAllFilesAccess) {
        return JSON.stringify({ opened: false })
      }
      return await nativeEngine.requestAllFilesAccess()
    },

    async scanLibrary(rootPath) {
      if (Platform.OS !== 'android' || !nativeEngine?.scanLibrary) {
        return JSON.stringify({
          rootPath: rootPath || '/storage/emulated/0/Just Manga',
          exists: false,
          scanMs: 0,
          series: [],
        })
      }
      return await nativeEngine.scanLibrary(rootPath || '')
    },

    async bootstrap(rootPath) {
      if (Platform.OS !== 'android' || !nativeEngine?.bootstrap) {
        const fallbackDir = rootPath || '/storage/emulated/0/Just Manga'
        return JSON.stringify({
          ping: {
            nativeOk: false,
            platform: Platform.OS,
            apiLevel: 0,
            abi: 'web',
            model: 'Browser Preview',
            hasAllFilesAccess: false,
            maxHeapMb: 0,
            defaultLibraryDir: '/storage/emulated/0/Just Manga',
          },
          stateRaw: '',
          library: {
            exists: false,
            rootPath: fallbackDir,
            scanMs: 0,
            fromCache: false,
            series: [],
          },
        })
      }
      return await nativeEngine.bootstrap(rootPath || '')
    },

    async scanLibraryIncremental(rootPath, forceFull) {
      if (Platform.OS !== 'android' || !nativeEngine?.scanLibraryIncremental) {
        return JSON.stringify({
          changed: false,
          rootPath: rootPath || '/storage/emulated/0/Just Manga',
          exists: false,
          scanMs: 0,
          series: [],
        })
      }
      return await nativeEngine.scanLibraryIncremental(rootPath || '', Boolean(forceFull))
    },

    async flushState() {
      if (Platform.OS === 'android' && nativeEngine?.flushState) {
        return await nativeEngine.flushState()
      }
      return JSON.stringify({ flushed: false })
    },

    async setVolumeKeysEnabled(enabled) {
      if (Platform.OS !== 'android' || !nativeEngine?.setVolumeKeysEnabled) {
        return JSON.stringify({ enabled: Boolean(enabled) })
      }
      return await nativeEngine.setVolumeKeysEnabled(Boolean(enabled))
    },

    async clearCache() {
      if (Platform.OS !== 'android' || !nativeEngine?.clearCache) {
        return JSON.stringify({ cleared: false })
      }
      return await nativeEngine.clearCache()
    },

    async loadState() {
      if (Platform.OS === 'android' && nativeEngine?.loadAppState) {
        return await nativeEngine.loadAppState()
      }
      return ''
    },

    async saveState(payload) {
      if (Platform.OS === 'android' && nativeEngine?.saveAppState) {
        return await nativeEngine.saveAppState(String(payload || ''))
      }
      return JSON.stringify({ saved: false })
    },

    async scrapeBangumi(seriesId, rawTitle) {
      const cleaned = cleanKeyword(rawTitle) || String(rawTitle || '').trim()
      if (!cleaned) {
        return JSON.stringify({ ok: false, seriesId: String(seriesId || '') })
      }
      try {
        // Step 1: Search Bangumi book subjects and pick best series match
        const searchRes = await fetchWithTimeout(
          BGM_SEARCH_API,
          {
            method: 'POST',
            headers: {
              'Content-Type': 'application/json',
              'User-Agent': BGM_USER_AGENT,
            },
            body: JSON.stringify({ keyword: cleaned, filter: { type: [1] } }),
          },
          9000
        )
        if (!searchRes.ok) {
          return JSON.stringify({ ok: false, seriesId: String(seriesId || '') })
        }
        const searchJson = await searchRes.json()
        const list = Array.isArray(searchJson?.data) ? searchJson.data : []
        if (list.length === 0) {
          return JSON.stringify({ ok: false, seriesId: String(seriesId || '') })
        }

        let best = list[0]
        let bestScore = scoreCandidate(best, rawTitle, cleaned)
        for (let i = 1; i < list.length; i++) {
          const sc = scoreCandidate(list[i], rawTitle, cleaned)
          if (sc > bestScore) {
            best = list[i]
            bestScore = sc
          }
        }

        const bgmId = Number(best.id || 0)
        // Step 2: Fetch full subject details so title, author (infobox), genres (tags), summary, and large cover are all complete
        let detail = best
        if (bgmId > 0) {
          try {
            const detailRes = await fetchWithTimeout(
              `${BGM_SUBJECT_API}/${bgmId}`,
              { headers: { 'User-Agent': BGM_USER_AGENT } },
              9000
            )
            if (detailRes.ok) {
              const detailJson = await detailRes.json()
              if (detailJson && typeof detailJson === 'object' && detailJson.id) {
                detail = detailJson
              }
            }
          } catch {
            // Fall back to search entry if detail fetch fails
          }
        }

        const title = String(detail.name_cn || detail.name || rawTitle || '').trim()
        const author = extractAuthorFromInfobox(detail.infobox)
        const summary = cleanSummaryText(detail.summary)
        const genres = extractGenresFromTags(detail.tags, detail.meta_tags, author, title, rawTitle)
        const remoteCover = detail.images?.large || detail.images?.medium || detail.images?.common || ''
        const coverUri = remoteCover ? await cacheBangumiCover(bgmId || Date.now(), remoteCover) : ''

        return JSON.stringify({
          ok: true,
          seriesId: String(seriesId || ''),
          bangumiId: bgmId,
          title,
          author,
          summary,
          genres,
          coverUri,
        })
      } catch {
        return JSON.stringify({ ok: false, seriesId: String(seriesId || '') })
      }
    },

    async checkUpdate(currentVersionCode) {
      const info = await fetchLatestReleaseInfo()
      const curCode = Number(currentVersionCode || 0)
      const hasUpdate = Boolean(info.found && info.versionCode > curCode)
      return JSON.stringify({
        ok: true,
        found: Boolean(info.found),
        hasUpdate,
        versionCode: info.versionCode || 0,
        versionName: info.versionName || '',
        notes: info.notes || '',
        releaseUrl: info.releaseUrl || '',
        apkUrl: info.apkUrl || '',
      })
    },

    async openDownload(url) {
      const target = String(url || '').trim()
      if (!target) return JSON.stringify({ opened: false })
      await Linking.openURL(target)
      return JSON.stringify({ opened: true })
    },
  })
}
