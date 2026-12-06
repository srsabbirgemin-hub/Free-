package com.example.data.repository

import java.net.InetAddress
import java.net.URL

object VideoUrlValidator {
  private val PLATFORM_PAGE_HOSTS =
    setOf(
      "youtube.com",
      "www.youtube.com",
      "m.youtube.com",
      "youtu.be",
      "music.youtube.com",
      "facebook.com",
      "www.facebook.com",
      "m.facebook.com",
      "fb.watch",
      "tiktok.com",
      "www.tiktok.com",
      "vm.tiktok.com",
      "vt.tiktok.com",
      "instagram.com",
      "www.instagram.com",
    )

  sealed class ValidationResult {
    data class Valid(val url: URL) : ValidationResult()
    data class Rejected(val reason: String) : ValidationResult()
  }

  fun isRestrictedPlatformPage(host: String): Boolean {
    val clean = host.lowercase().trim()
    return clean in PLATFORM_PAGE_HOSTS ||
      PLATFORM_PAGE_HOSTS.any { clean.endsWith(".$it") }
  }

  fun validatePublicHttpUrl(rawUrl: String): ValidationResult {
    val trimmed = rawUrl.trim()
    if (trimmed.isBlank()) {
      return ValidationResult.Rejected("Please enter a video URL.")
    }
    val parsed =
      runCatching { URL(trimmed) }.getOrNull()
        ?: return ValidationResult.Rejected("Invalid URL format.")

    val scheme = parsed.protocol.lowercase()
    if (scheme != "http" && scheme != "https") {
      return ValidationResult.Rejected("Only http:// or https:// video links are supported.")
    }

    val host = parsed.host.lowercase().trim()
    if (host.isBlank()) {
      return ValidationResult.Rejected("URL must contain a valid host.")
    }

    if (isRestrictedPlatformPage(host)) {
      return ValidationResult.Rejected(
        "YouTube, Facebook, TikTok বা Instagram-এর পেজ লিংক সরাসরি ডাউনলোড করা Google Play ও প্ল্যাটফর্ম নীতিমালা অনুযায়ী সমর্থিত নয়। অনুগ্রহ করে সরাসরি .mp4 / .webm ভিডিও লিংক দিন অথবা ফোনে থাকা ভিডিও 'Choose Single Video' দিয়ে যোগ করুন।"
      )
    }

    if (host == "localhost" || host == "127.0.0.1" || host == "::1") {
      return ValidationResult.Rejected("Localhost addresses are not allowed.")
    }

    return ValidationResult.Valid(parsed)
  }

  fun isPublicInetAddressSafe(host: String): Boolean {
    return runCatching {
      val addresses = InetAddress.getAllByName(host)
      addresses.isNotEmpty() &&
        addresses.none { addr ->
          addr.isLoopbackAddress ||
            addr.isSiteLocalAddress ||
            addr.isLinkLocalAddress ||
            addr.isAnyLocalAddress ||
            addr.isMulticastAddress
        }
    }.getOrDefault(false)
  }
}
