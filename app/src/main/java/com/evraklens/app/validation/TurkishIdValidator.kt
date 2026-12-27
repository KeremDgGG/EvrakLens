package com.evraklens.app.validation

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class IdCheckResult(
    val cleaned: String,
    val idType: String,
    val isValid: Boolean,
    val message: String
)

object TurkishIdValidator {

    private val trLocale = Locale.forLanguageTag("tr-TR")

    fun extractDigits(raw: String): String {
        return raw.filter { it.isDigit() }
    }

    fun inspectIdNumber(raw: String): IdCheckResult {
        val digits = extractDigits(raw)
        if (digits.isEmpty()) {
            return IdCheckResult(
                cleaned = "",
                idType = "",
                isValid = true,
                message = "Belgede yer almıyor"
            )
        }
        return when (digits.length) {
            11 -> {
                val ok = isValidTckn(digits)
                IdCheckResult(
                    cleaned = digits,
                    idType = "TCKN",
                    isValid = ok,
                    message = if (ok) "TCKN doğrulandı" else "TCKN kontrol basamağı uyuşmuyor"
                )
            }
            10 -> {
                val ok = isValidVkn(digits)
                IdCheckResult(
                    cleaned = digits,
                    idType = "VKN",
                    isValid = ok,
                    message = if (ok) "VKN doğrulandı" else "VKN kontrol basamağı uyuşmuyor"
                )
            }
            else -> {
                IdCheckResult(
                    cleaned = digits,
                    idType = "Bilinmiyor",
                    isValid = false,
                    message = "Kimlik numarası 10 veya 11 haneli olmalı"
                )
            }
        }
    }

    fun isValidTckn(raw: String): Boolean {
        val digits = extractDigits(raw)
        if (digits.length != 11 || digits[0] == '0') return false
        val d = digits.map { it - '0' }
        val oddSum = d[0] + d[2] + d[4] + d[6] + d[8]
        val evenSum = d[1] + d[3] + d[5] + d[7]
        val digit10 = Math.floorMod((oddSum * 7) - evenSum, 10)
        if (d[9] != digit10) return false
        val firstTenSum = d.take(10).sum()
        val digit11 = firstTenSum % 10
        return d[10] == digit11
    }

    fun isValidVkn(raw: String): Boolean {
        val digits = extractDigits(raw)
        if (digits.length != 10) return false
        val v = digits.map { it - '0' }
        var total = 0
        for (i in 0..8) {
            val weight = 9 - i
            val tmp = (v[i] + weight) % 10
            val p = (tmp * (1 shl weight)) % 9
            total += if (tmp != 0 && p == 0) 9 else p
        }
        val expected = (10 - (total % 10)) % 10
        return v[9] == expected
    }

    fun parseAmountToKurus(raw: String): Long {
        val filtered = raw.replace(" ", "").filter { it.isDigit() || it == '.' || it == ',' }
        if (filtered.isEmpty()) return 0L

        val lastDot = filtered.lastIndexOf('.')
        val lastComma = filtered.lastIndexOf(',')

        val normalized = when {
            lastDot >= 0 && lastComma >= 0 -> {
                if (lastComma > lastDot) {
                    filtered.replace(".", "").replace(',', '.')
                } else {
                    filtered.replace(",", "")
                }
            }
            lastComma >= 0 -> {
                val decimals = filtered.length - lastComma - 1
                if (decimals in 1..2) {
                    filtered.replace(',', '.')
                } else {
                    filtered.replace(",", "")
                }
            }
            lastDot >= 0 -> {
                val decimals = filtered.length - lastDot - 1
                if (decimals in 1..2) {
                    filtered
                } else {
                    filtered.replace(".", "")
                }
            }
            else -> filtered
        }

        return runCatching {
            val bd = BigDecimal(normalized)
            if (bd < BigDecimal.ZERO) return 0L
            bd.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).toLong()
        }.getOrDefault(0L)
    }

    fun formatKurusInput(kurus: Long): String {
        if (kurus <= 0L) return ""
        val symbols = DecimalFormatSymbols(trLocale).apply {
            groupingSeparator = '.'
            decimalSeparator = ','
        }
        val df = DecimalFormat("#,##0.00", symbols)
        return df.format(BigDecimal.valueOf(kurus, 2))
    }

    fun formatTurkishCurrency(kurus: Long, currency: String = "TL"): String {
        val safeKurus = kurus.coerceAtLeast(0L)
        val symbols = DecimalFormatSymbols(trLocale).apply {
            groupingSeparator = '.'
            decimalSeparator = ','
        }
        val df = DecimalFormat("#,##0.00", symbols)
        val unit = currency.trim().ifEmpty { "TL" }
        return "${df.format(BigDecimal.valueOf(safeKurus, 2))} $unit"
    }

    fun formatCompactCurrencyForFile(kurus: Long, currency: String = "TL"): String {
        if (kurus <= 0L) return ""
        val bd = BigDecimal.valueOf(kurus, 2)
        val raw = if (kurus % 100L == 0L) {
            bd.toLong().toString()
        } else {
            bd.toPlainString().replace('.', ',')
        }
        return "$raw ${currency.trim().ifEmpty { "TL" }}"
    }

    fun foldTurkishToAscii(input: String): String {
        return input
            .replace('ç', 'c').replace('Ç', 'C')
            .replace('ğ', 'g').replace('Ğ', 'G')
            .replace('ı', 'i').replace('İ', 'I')
            .replace('ö', 'o').replace('Ö', 'O')
            .replace('ş', 's').replace('Ş', 'S')
            .replace('ü', 'u').replace('Ü', 'U')
    }

    fun normalizeName(input: String): String {
        val ascii = foldTurkishToAscii(input.trim().lowercase(trLocale))
        return ascii
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun slugify(input: String, maxLen: Int = 44): String {
        val normalized = normalizeName(input).replace(' ', '_')
        return normalized.take(maxLen).trim('_').ifEmpty { "genel" }
    }

    fun safeFileComponent(input: String, maxLen: Int = 38): String {
        val cleaned = input
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '.')
        return cleaned.take(maxLen).trim(' ', '.')
    }

    fun todayTurkishDate(): String {
        return SimpleDateFormat("dd.MM.yyyy", trLocale).format(Date())
    }
}
