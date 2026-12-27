package com.evraklens.app.model

enum class DocumentType(val label: String, val fileTag: String) {
    CEK("Çek", "Cek"),
    BONO("Bono", "Bono"),
    MAHKEME("Mahkeme ve İcra Evrakı", "Evrak");

    companion object {
        fun fromName(raw: String): DocumentType {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MAHKEME
        }
    }
}

enum class DocumentStatus(val label: String) {
    IHTIYATI_HACIZ("İhtiyati Haciz Hazırlık"),
    TAKIBE_HAZIR("Takibe Hazır"),
    ARSIV("Arşiv");

    companion object {
        fun fromName(raw: String): DocumentStatus {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: IHTIYATI_HACIZ
        }
    }
}

enum class PartyRole(val label: String) {
    ALACAKLI("Alacaklı"),
    KESIDECI("Keşideci"),
    DUZENLEYEN("Düzenleyen"),
    KEFIL("Kefil"),
    CIRANTA("Ciranta"),
    DIGER("İlgili Kişi");

    companion object {
        fun fromName(raw: String): PartyRole {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DIGER
        }
    }
}

enum class ScanFilter(val label: String) {
    COLOR_CLEAN("Renkli Temiz"),
    GRAYSCALE_HIGH_CONTRAST("Gri Kontrast"),
    BW_TEXT("Siyah Beyaz"),
    ORIGINAL("Orijinal")
}

data class PartyInfo(
    val id: Long = 0L,
    val role: PartyRole,
    val name: String,
    val idNumber: String = "",
    val idType: String = "",
    val idValid: Boolean = true,
    val sourceHint: String = ""
)

data class CreditorFolder(
    val id: Long = 0L,
    val name: String,
    val normalizedName: String,
    val taxOrTcNo: String = "",
    val notes: String = "",
    val folderSlug: String,
    val documentCount: Int = 0,
    val totalAmountKurus: Long = 0L,
    val totalPaidKurus: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val totalRemainingKurus: Long
        get() = (totalAmountKurus - totalPaidKurus).coerceAtLeast(0L)
}

data class EvrakDocument(
    val id: Long = 0L,
    val creditorId: Long = 0L,
    val creditorName: String = "",
    val creditorIdNo: String = "",
    val docType: DocumentType,
    val status: DocumentStatus = DocumentStatus.IHTIYATI_HACIZ,
    val title: String = "",
    val pdfPath: String = "",
    val tiffPath: String = "",
    val amountKurus: Long = 0L,
    val paidKurus: Long = 0L,
    val writtenAmountText: String = "",
    val currency: String = "TL",
    val issueDate: String = "",
    val dueOrIbrazDate: String = "",
    val placeOfIssue: String = "",
    val bankOrCourtName: String = "",
    val serialOrCaseNo: String = "",
    val hasDishonorStamp: Boolean = false,
    val hasTakasPayment: Boolean = false,
    val hasProtest: Boolean = false,
    val paymentNote: String = "",
    val autoSummary: String = "",
    val officeNote: String = "",
    val warnings: List<String> = emptyList(),
    val aiSource: String = "",
    val parties: List<PartyInfo> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val remainingKurus: Long
        get() = (amountKurus - paidKurus).coerceAtLeast(0L)

    val debtors: List<PartyInfo>
        get() = parties.filter { it.role != PartyRole.ALACAKLI }

    val primaryDebtor: PartyInfo?
        get() = debtors.firstOrNull {
            it.role == PartyRole.KESIDECI || it.role == PartyRole.DUZENLEYEN
        } ?: debtors.firstOrNull()
}

data class AiAnalysisResult(
    val providerLabel: String,
    val suggestedCreditorName: String = "",
    val suggestedCreditorIdNo: String = "",
    val creditorSourceHint: String = "",
    val endorsementCandidates: List<PartyInfo> = emptyList(),
    val debtors: List<PartyInfo> = emptyList(),
    val amountKurus: Long = 0L,
    val paidKurus: Long = 0L,
    val writtenAmountText: String = "",
    val currency: String = "TL",
    val issueDate: String = "",
    val dueOrIbrazDate: String = "",
    val placeOfIssue: String = "",
    val bankOrCourtName: String = "",
    val serialOrCaseNo: String = "",
    val hasDishonorStamp: Boolean = false,
    val hasTakasPayment: Boolean = false,
    val hasProtest: Boolean = false,
    val paymentNote: String = "",
    val aiSummaryNote: String = "",
    val uncertainFields: List<String> = emptyList()
)

data class DashboardStats(
    val creditorCount: Int = 0,
    val documentCount: Int = 0,
    val pendingIhtiyatiCount: Int = 0,
    val totalRemainingKurus: Long = 0L
)
