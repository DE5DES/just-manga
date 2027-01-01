package com.de5des.justmanga.engine

import java.util.Locale

object NaturalOrder : Comparator<String> {
  override fun compare(a: String?, b: String?): Int {
    if (a === b) return 0
    if (a == null) return -1
    if (b == null) return 1

    var ia = 0
    var ib = 0
    val na = a.length
    val nb = b.length

    while (ia < na && ib < nb) {
      val ca = a[ia]
      val cb = b[ib]
      val da = ca.isDigit()
      val db = cb.isDigit()

      if (da && db) {
        val startA = ia
        while (ia < na && a[ia].isDigit()) ia++
        val startB = ib
        while (ib < nb && b[ib].isDigit()) ib++

        var trimA = startA
        while (trimA < ia - 1 && a[trimA] == '0') trimA++
        var trimB = startB
        while (trimB < ib - 1 && b[trimB] == '0') trimB++

        val lenA = ia - trimA
        val lenB = ib - trimB
        if (lenA != lenB) return lenA.compareTo(lenB)

        for (k in 0 until lenA) {
          val diff = a[trimA + k].compareTo(b[trimB + k])
          if (diff != 0) return diff
        }
        val rawLenA = ia - startA
        val rawLenB = ib - startB
        if (rawLenA != rawLenB) return rawLenA.compareTo(rawLenB)
      } else {
        val la = ca.lowercaseChar()
        val lb = cb.lowercaseChar()
        if (la != lb) return la.compareTo(lb)
        ia++
        ib++
      }
    }
    return (na - ia).compareTo(nb - ib)
  }

  private val IMAGE_EXTS = setOf(
    "jpg", "jpeg", "png", "webp", "gif", "bmp", "tif", "tiff", "avif", "heic", "heif"
  )

  private val ARCHIVE_EXTS = setOf(
    "cbz", "zip", "cbr", "rar", "cb7", "7z", "cbt", "tar", "epub", "pdf"
  )

  fun extOf(name: String): String {
    val dot = name.lastIndexOf('.')
    if (dot < 0 || dot >= name.length - 1) return ""
    return name.substring(dot + 1).lowercase(Locale.ROOT)
  }

  fun isImageName(name: String): Boolean {
    val base = name.substringAfterLast('/').substringAfterLast('\\')
    if (base.isEmpty() || base.startsWith(".") || base.startsWith("__MACOSX")) return false
    if (name.contains("__MACOSX/") || name.contains("/._")) return false
    return extOf(base) in IMAGE_EXTS
  }

  fun isCoverFileName(name: String): Boolean {
    val lower = name.lowercase(Locale.ROOT)
    val stem = lower.substringBeforeLast('.')
    return extOf(lower) in IMAGE_EXTS && (stem == "cover" || stem == "folder" || stem == "poster")
  }

  fun isSupportedChapterFile(name: String): Boolean {
    if (name.startsWith(".")) return false
    return extOf(name) in ARCHIVE_EXTS
  }

  fun stripExtension(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0) name.substring(0, dot) else name
  }
}
