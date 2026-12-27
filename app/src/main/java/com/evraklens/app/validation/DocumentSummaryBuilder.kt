package com.evraklens.app.validation

import com.evraklens.app.model.DocumentType
import com.evraklens.app.model.EvrakDocument

object DocumentSummaryBuilder {

    fun buildWarnings(doc: EvrakDocument): List<String> {
        val warnings = mutableListOf<String>()

        if (doc.creditorName.isBlank()) {
            warnings.add("Alacaklı adı belirlenemedi.")
        }

        if (doc.creditorIdNo.isNotBlank()) {
            val check = TurkishIdValidator.inspectIdNumber(doc.creditorIdNo)
            if (!check.isValid) {
                warnings.add("Alacaklı kimlik bilgisi hatalı olabilir: ${check.message}.")
            }
        } else if (doc.docType != DocumentType.MAHKEME) {
            warnings.add("Alacaklıya ait TC veya vergi numarası belgede görülmedi.")
        }

        if (doc.docType != DocumentType.MAHKEME) {
            if (doc.amountKurus <= 0L) {
                warnings.add("Evrak tutarı okunamadı veya sıfır görünüyor.")
            }
            if (doc.paidKurus > doc.amountKurus && doc.amountKurus > 0L) {
                warnings.add("Kısmi ödeme tutarı evrak bedelinden büyük görünüyor.")
            }
            if (doc.debtors.isEmpty()) {
                warnings.add("En az bir borçlu bilgisi girilmeli.")
            } else {
                doc.debtors.forEach { debtor ->
                    if (debtor.idNumber.isBlank()) {
                        warnings.add("${debtor.name} için TC veya vergi numarası belgede görülmedi.")
                    } else {
                        val idCheck = TurkishIdValidator.inspectIdNumber(debtor.idNumber)
                        if (!idCheck.isValid) {
                            warnings.add("${debtor.name} için kimlik kontrolü başarısız: ${idCheck.message}.")
                        }
                    }
                }
            }
            if (doc.placeOfIssue.isBlank()) {
                warnings.add("Keşide veya düzenleme yeri tespit edilmedi; şekil şartı kontrol edilmeli.")
            }
            if (doc.issueDate.isBlank()) {
                warnings.add("Düzenleme tarihi tespit edilmedi.")
            }
        } else {
            if (doc.bankOrCourtName.isBlank()) {
                warnings.add("Mahkeme veya icra dairesi adı girilmedi.")
            }
            if (doc.serialOrCaseNo.isBlank()) {
                warnings.add("Esas veya dosya numarası girilmedi.")
            }
        }

        return warnings
    }

    fun buildAutoSummary(doc: EvrakDocument): String {
        val sb = StringBuilder()

        when (doc.docType) {
            DocumentType.CEK -> {
                val bedel = TurkishIdValidator.formatTurkishCurrency(doc.amountKurus, doc.currency)
                sb.append("$bedel bedelli çek")
                if (doc.bankOrCourtName.isNotBlank()) {
                    sb.append(", ${doc.bankOrCourtName}")
                }
                if (doc.serialOrCaseNo.isNotBlank()) {
                    sb.append(" seri no ${doc.serialOrCaseNo}")
                }
                sb.append(" kaydıyla oluşturuldu.")

                if (doc.hasDishonorStamp) {
                    sb.append(" Arka yüzde karşılıksızdır şerhi tespit edildi.")
                    if (doc.dueOrIbrazDate.isNotBlank()) {
                        sb.append(" İbraz tarihi ${doc.dueOrIbrazDate} olarak okundu.")
                    }
                } else {
                    sb.append(" Arka yüzde karşılıksızdır kaşesi işaretlenmedi.")
                }

                if (doc.paidKurus > 0L) {
                    val paidStr = TurkishIdValidator.formatTurkishCurrency(doc.paidKurus, doc.currency)
                    val remStr = TurkishIdValidator.formatTurkishCurrency(doc.remainingKurus, doc.currency)
                    val kaynak = if (doc.hasTakasPayment) {
                        "Takas sistemi kapsamında"
                    } else {
                        "Banka veya kısmi ödeme kaydıyla"
                    }
                    sb.append(" $kaynak $paidStr ödeme düşülerek bakiye asıl alacak $remStr hesaplandı.")
                } else {
                    sb.append(" Takas veya kısmi ödeme kaydı görülmedi; bakiye asıl alacak evrak bedeline eşittir.")
                }
                sb.append(" Faiz ve çek tazminatı bu tutara dahil değildir.")
            }

            DocumentType.BONO -> {
                val bedel = TurkishIdValidator.formatTurkishCurrency(doc.amountKurus, doc.currency)
                sb.append("$bedel bedelli bono kaydı oluşturuldu.")
                if (doc.dueOrIbrazDate.isNotBlank()) {
                    sb.append(" Vade tarihi ${doc.dueOrIbrazDate}.")
                }
                if (doc.hasProtest) {
                    sb.append(" Protesto şerhi mevcut olarak işaretlendi.")
                }
                if (doc.paidKurus > 0L) {
                    val paidStr = TurkishIdValidator.formatTurkishCurrency(doc.paidKurus, doc.currency)
                    val remStr = TurkishIdValidator.formatTurkishCurrency(doc.remainingKurus, doc.currency)
                    sb.append(" Toplam $paidStr ödeme düşülerek bakiye asıl alacak $remStr olarak hesaplandı.")
                } else {
                    sb.append(" Kısmi ödeme kaydı görülmedi; bakiye asıl alacak bono bedeline eşittir.")
                }
                sb.append(" Faiz ve feriler bu tutara dahil değildir.")
            }

            DocumentType.MAHKEME -> {
                val kurum = doc.bankOrCourtName.ifBlank { "Mahkeme veya İcra Dairesi" }
                val esas = doc.serialOrCaseNo.ifBlank { "esas no belirtilmedi" }
                sb.append("$kurum, $esas sayılı dosyaya ilişkin evrak.")
                if (doc.issueDate.isNotBlank()) {
                    sb.append(" Belge tarihi ${doc.issueDate}.")
                }
                if (doc.dueOrIbrazDate.isNotBlank()) {
                    sb.append(" Tebliğ veya kritik tarih ${doc.dueOrIbrazDate}.")
                }
            }
        }

        if (doc.paymentNote.isNotBlank()) {
            sb.append(" Ödeme notu: ${doc.paymentNote.trim()}.")
        }
        if (doc.writtenAmountText.isNotBlank()) {
            sb.append(" Yazıyla bedel: ${doc.writtenAmountText.trim()}.")
        }

        val missingIds = doc.debtors.filter { it.idNumber.isBlank() }.map { it.name }
        if (missingIds.isNotEmpty() && doc.docType != DocumentType.MAHKEME) {
            sb.append(" Kimlik numarası belgede yer almayan borçlular takip öncesi sorgulanmalıdır: ${missingIds.joinToString(", ")}.")
        }

        return sb.toString().trim()
    }

    fun buildDocumentTitle(doc: EvrakDocument): String {
        return when (doc.docType) {
            DocumentType.CEK, DocumentType.BONO -> {
                val debtor = doc.primaryDebtor?.name.orEmpty().ifBlank { "Borçlu Belirsiz" }
                val amount = if (doc.amountKurus > 0L) {
                    TurkishIdValidator.formatTurkishCurrency(doc.amountKurus, doc.currency)
                } else {
                    "Tutar Belirsiz"
                }
                "${doc.docType.label} - $debtor - $amount"
            }
            DocumentType.MAHKEME -> {
                val court = doc.bankOrCourtName.ifBlank { "Mahkeme Evrakı" }
                val caseNo = doc.serialOrCaseNo.ifBlank { doc.issueDate.ifBlank { TurkishIdValidator.todayTurkishDate() } }
                "$court - $caseNo"
            }
        }
    }

    fun buildCleanPdfBaseName(doc: EvrakDocument): String {
        val creditor = TurkishIdValidator.safeFileComponent(
            doc.creditorName.ifBlank { "Alacakli" },
            maxLen = 28
        )
        val datePart = TurkishIdValidator.safeFileComponent(
            doc.issueDate.ifBlank { TurkishIdValidator.todayTurkishDate() },
            maxLen = 14
        )
        return when (doc.docType) {
            DocumentType.CEK, DocumentType.BONO -> {
                val debtor = TurkishIdValidator.safeFileComponent(
                    doc.primaryDebtor?.name.orEmpty().ifBlank { "Borclu" },
                    maxLen = 28
                )
                val amount = TurkishIdValidator.safeFileComponent(
                    TurkishIdValidator.formatCompactCurrencyForFile(doc.amountKurus, doc.currency),
                    maxLen = 18
                )
                listOf(creditor, debtor, amount, doc.docType.fileTag, datePart)
                    .filter { it.isNotBlank() }
                    .joinToString(" - ")
            }
            DocumentType.MAHKEME -> {
                val court = TurkishIdValidator.safeFileComponent(
                    doc.bankOrCourtName.ifBlank { "Mahkeme" },
                    maxLen = 30
                )
                val caseNo = TurkishIdValidator.safeFileComponent(
                    doc.serialOrCaseNo.ifBlank { "Dosya" },
                    maxLen = 20
                )
                listOf(creditor, court, caseNo, datePart)
                    .filter { it.isNotBlank() }
                    .joinToString(" - ")
            }
        }
    }

    fun buildClipboardText(doc: EvrakDocument): String {
        val lines = mutableListOf<String>()
        lines.add("${doc.docType.label} | ${doc.status.label}")
        if (doc.creditorName.isNotBlank()) {
            val idText = if (doc.creditorIdNo.isNotBlank()) " | No: ${doc.creditorIdNo}" else " | No: Belgede yer almıyor"
            lines.add("Alacaklı: ${doc.creditorName}$idText")
        }
        if (doc.debtors.isNotEmpty()) {
            lines.add("Borçlular:")
            doc.debtors.forEachIndexed { index, party ->
                val idInfo = if (party.idNumber.isNotBlank()) {
                    "${party.idType.ifBlank { "No" }}: ${party.idNumber}"
                } else {
                    "TC veya vergi no belgede yer almıyor"
                }
                lines.add("${index + 1}. ${party.name} - ${party.role.label} - $idInfo")
            }
        }
        if (doc.docType != DocumentType.MAHKEME) {
            lines.add("Evrak Bedeli: ${TurkishIdValidator.formatTurkishCurrency(doc.amountKurus, doc.currency)}")
            lines.add("Kısmi veya Takas Ödemesi: ${TurkishIdValidator.formatTurkishCurrency(doc.paidKurus, doc.currency)}")
            lines.add("Bakiye Asıl Alacak: ${TurkishIdValidator.formatTurkishCurrency(doc.remainingKurus, doc.currency)}")
        }
        if (doc.bankOrCourtName.isNotBlank()) {
            lines.add("Banka veya Merci: ${doc.bankOrCourtName}")
        }
        if (doc.serialOrCaseNo.isNotBlank()) {
            lines.add("Seri veya Esas No: ${doc.serialOrCaseNo}")
        }
        if (doc.issueDate.isNotBlank()) {
            lines.add("Düzenleme veya Belge Tarihi: ${doc.issueDate}")
        }
        if (doc.dueOrIbrazDate.isNotBlank()) {
            lines.add("İbraz, Vade veya Tebliğ Tarihi: ${doc.dueOrIbrazDate}")
        }
        if (doc.placeOfIssue.isNotBlank()) {
            lines.add("Düzenleme Yeri: ${doc.placeOfIssue}")
        }
        if (doc.autoSummary.isNotBlank()) {
            lines.add("Açıklama: ${doc.autoSummary}")
        }
        if (doc.officeNote.isNotBlank()) {
            lines.add("Ofis Notu: ${doc.officeNote}")
        }
        return lines.joinToString("\n")
    }

    fun buildCsv(documents: List<EvrakDocument>): String {
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.appendLine(
            listOf(
                "Belge Türü",
                "Durum",
                "Alacaklı",
                "Alacaklı No",
                "Birincil Borçlu",
                "Borçlu No",
                "Tüm Borçlular",
                "Banka veya Merci",
                "Seri veya Esas No",
                "Tarih",
                "İbraz Vade Tarihi",
                "Evrak Bedeli",
                "Ödenen",
                "Bakiye",
                "Para Birimi",
                "Karşılıksız",
                "Takas Ödeme",
                "Protesto",
                "Açıklama",
                "Ofis Notu"
            ).joinToString(";")
        )

        fun escapeCsv(value: String): String {
            val cleaned = value.replace("\r", " ").replace("\n", " ").replace("\"", "\"\"")
            return "\"$cleaned\""
        }

        documents.forEach { doc ->
            val allDebtors = doc.debtors.joinToString(" | ") {
                val idPart = if (it.idNumber.isNotBlank()) " ${it.idNumber}" else ""
                "${it.name} [${it.role.label}]$idPart"
            }
            val row = listOf(
                doc.docType.label,
                doc.status.label,
                doc.creditorName,
                doc.creditorIdNo,
                doc.primaryDebtor?.name.orEmpty(),
                doc.primaryDebtor?.idNumber.orEmpty(),
                allDebtors,
                doc.bankOrCourtName,
                doc.serialOrCaseNo,
                doc.issueDate,
                doc.dueOrIbrazDate,
                TurkishIdValidator.formatKurusInput(doc.amountKurus),
                TurkishIdValidator.formatKurusInput(doc.paidKurus),
                TurkishIdValidator.formatKurusInput(doc.remainingKurus),
                doc.currency,
                if (doc.hasDishonorStamp) "Evet" else "Hayır",
                if (doc.hasTakasPayment) "Evet" else "Hayır",
                if (doc.hasProtest) "Evet" else "Hayır",
                doc.autoSummary,
                doc.officeNote
            ).joinToString(";") { escapeCsv(it) }
            sb.appendLine(row)
        }

        return sb.toString()
    }
}
