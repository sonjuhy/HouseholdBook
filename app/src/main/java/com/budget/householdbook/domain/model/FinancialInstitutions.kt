package com.budget.householdbook.domain.model

/**
 * 금융기관 분류 (설정 화면 목록의 묶음 순서)
 */
enum class InstitutionGroup(val displayName: String) {
    COMMERCIAL("시중은행"),
    SPECIAL("특수은행"),
    INTERNET("인터넷은행"),
    REGIONAL("지방은행"),
    COOPERATIVE("상호금융·우체국"),
    CARD_PAY("카드·간편결제")
}

/**
 * 결제·입출금 알림을 읽어올 수 있는 금융기관
 * @param packageNames Google Play 앱 패키지 이름 (2026-10 Play 스토어에서 확인)
 * @param textAliases 문자·알림 본문에서 이 금융기관을 알아보는 단어 (짧고 흔한 단어는 오인식이 생기므로 넣지 않음)
 */
data class FinancialInstitution(
    val id: String,
    val displayName: String,
    val group: InstitutionGroup,
    val packageNames: List<String>,
    val textAliases: List<String>
)

/**
 * 국내 은행·카드 금융기관 목록과 알림/문자 → 금융기관 판별
 */
object FinancialInstitutions {

    /** 목록에 없는 금융 앱(이름에 bank·card·pay 등이 들어간 앱)과 금융사를 알 수 없는 문자 */
    const val OTHER_ID = "OTHER"
    const val OTHER_DISPLAY_NAME = "그 외 금융 앱·문자"

    val ALL: List<FinancialInstitution> = listOf(
        // 시중은행
        FinancialInstitution(
            id = "KB", displayName = "KB국민은행", group = InstitutionGroup.COMMERCIAL,
            packageNames = listOf("com.kbstar.kbbank"),
            textAliases = listOf("KB국민은행", "국민은행", "KB스타뱅킹", "KB국민", "[KB]")
        ),
        FinancialInstitution(
            id = "SHINHAN", displayName = "신한은행", group = InstitutionGroup.COMMERCIAL,
            packageNames = listOf("com.shinhan.sbanking"),
            textAliases = listOf("신한은행", "신한SOL", "슈퍼SOL", "[신한]")
        ),
        FinancialInstitution(
            id = "WOORI", displayName = "우리은행", group = InstitutionGroup.COMMERCIAL,
            packageNames = listOf("com.wooribank.smart.npib"),
            textAliases = listOf("우리은행", "우리WON", "[우리]")
        ),
        FinancialInstitution(
            id = "HANA", displayName = "하나은행", group = InstitutionGroup.COMMERCIAL,
            packageNames = listOf("com.hanabank.oqf", "com.kebhana.hanapush"),
            textAliases = listOf("하나은행", "하나원큐", "[하나]")
        ),
        FinancialInstitution(
            id = "SC", displayName = "SC제일은행", group = InstitutionGroup.COMMERCIAL,
            packageNames = listOf("com.scbank.ma30"),
            textAliases = listOf("SC제일은행", "SC제일", "제일은행")
        ),
        FinancialInstitution(
            id = "CITI", displayName = "한국씨티은행", group = InstitutionGroup.COMMERCIAL,
            packageNames = listOf("kr.co.citibank.citimobile"),
            textAliases = listOf("한국씨티은행", "씨티은행", "씨티")
        ),
        // 특수은행
        FinancialInstitution(
            id = "NH", displayName = "NH농협은행", group = InstitutionGroup.SPECIAL,
            packageNames = listOf("nh.smart.banking", "com.nonghyup.nhallonebank"),
            textAliases = listOf("NH농협은행", "농협은행", "NH농협", "NH올원", "[농협]", "농협")
        ),
        FinancialInstitution(
            id = "IBK", displayName = "IBK기업은행", group = InstitutionGroup.SPECIAL,
            packageNames = listOf("com.ibk.android.ionebank"),
            textAliases = listOf("IBK기업은행", "기업은행", "i-ONE", "IBK")
        ),
        FinancialInstitution(
            id = "KDB", displayName = "KDB산업은행", group = InstitutionGroup.SPECIAL,
            packageNames = listOf("co.kr.kdb.android.smartkdb"),
            textAliases = listOf("KDB산업은행", "산업은행", "KDB")
        ),
        FinancialInstitution(
            id = "SUHYUP", displayName = "Sh수협은행", group = InstitutionGroup.SPECIAL,
            packageNames = listOf("com.suhyup.psmb", "com.suhyup.pesmb"),
            textAliases = listOf("Sh수협은행", "수협은행", "수협")
        ),
        // 인터넷은행 (로그인 없는 웹 조회 서비스 없음 → 알림 수집)
        FinancialInstitution(
            id = "KAKAOBANK", displayName = "카카오뱅크", group = InstitutionGroup.INTERNET,
            packageNames = listOf("com.kakaobank.channel"),
            textAliases = listOf("카카오뱅크")
        ),
        FinancialInstitution(
            id = "KBANK", displayName = "케이뱅크", group = InstitutionGroup.INTERNET,
            packageNames = listOf("com.kbankwith.smartbank"),
            textAliases = listOf("케이뱅크", "K뱅크")
        ),
        FinancialInstitution(
            id = "TOSS", displayName = "토스뱅크·토스", group = InstitutionGroup.INTERNET,
            packageNames = listOf("viva.republica.toss"),
            textAliases = listOf("토스뱅크", "토스")
        ),
        // 지방은행
        FinancialInstitution(
            id = "BUSAN", displayName = "BNK부산은행", group = InstitutionGroup.REGIONAL,
            packageNames = listOf("kr.co.busanbank.mbp"),
            textAliases = listOf("BNK부산은행", "부산은행")
        ),
        FinancialInstitution(
            id = "KYONGNAM", displayName = "BNK경남은행", group = InstitutionGroup.REGIONAL,
            packageNames = listOf("com.knb.psb"),
            textAliases = listOf("BNK경남은행", "경남은행")
        ),
        FinancialInstitution(
            id = "IM", displayName = "iM뱅크(대구은행)", group = InstitutionGroup.REGIONAL,
            packageNames = listOf("kr.co.dgb.dgbm"),
            textAliases = listOf("iM뱅크", "아이엠뱅크", "대구은행", "DGB")
        ),
        FinancialInstitution(
            id = "KWANGJU", displayName = "광주은행", group = InstitutionGroup.REGIONAL,
            packageNames = listOf("com.kjbank.asb.pbanking"),
            textAliases = listOf("광주은행")
        ),
        FinancialInstitution(
            id = "JEONBUK", displayName = "전북은행", group = InstitutionGroup.REGIONAL,
            packageNames = listOf("kr.co.jbbank.privatebank"),
            textAliases = listOf("전북은행")
        ),
        FinancialInstitution(
            id = "JEJU", displayName = "제주은행", group = InstitutionGroup.REGIONAL,
            packageNames = listOf("com.jejubank.smartnew"),
            textAliases = listOf("제주은행")
        ),
        // 상호금융·우체국
        FinancialInstitution(
            id = "NHCOK", displayName = "지역농축협(NH콕뱅크)", group = InstitutionGroup.COOPERATIVE,
            packageNames = listOf("nh.smart.nhcok"),
            textAliases = listOf("콕뱅크", "농축협")
        ),
        FinancialInstitution(
            id = "MG", displayName = "새마을금고", group = InstitutionGroup.COOPERATIVE,
            packageNames = listOf("com.smg.spbs"),
            textAliases = listOf("새마을금고", "MG더뱅킹")
        ),
        FinancialInstitution(
            id = "CU", displayName = "신협", group = InstitutionGroup.COOPERATIVE,
            packageNames = listOf("kr.co.cu.onbank"),
            textAliases = listOf("신협")
        ),
        FinancialInstitution(
            id = "EPOST", displayName = "우체국", group = InstitutionGroup.COOPERATIVE,
            packageNames = listOf("com.epost.psf.sdsi"),
            textAliases = listOf("우체국")
        ),
        // 카드·간편결제
        FinancialInstitution(
            id = "KBCARD", displayName = "KB국민카드(KB Pay)", group = InstitutionGroup.CARD_PAY,
            packageNames = listOf("com.kbcard.cxh.appcard"),
            textAliases = listOf("KB국민카드", "KB Pay", "KB카드")
        ),
        FinancialInstitution(
            id = "SHINHANCARD", displayName = "신한카드(SOL페이)", group = InstitutionGroup.CARD_PAY,
            packageNames = listOf("com.shcard.smartpay"),
            textAliases = listOf("신한카드", "SOL페이")
        ),
        FinancialInstitution(
            id = "HYUNDAICARD", displayName = "현대카드", group = InstitutionGroup.CARD_PAY,
            packageNames = listOf("com.hyundaicard.appcard"),
            textAliases = listOf("현대카드")
        )
    )

    /** 처음에는 모든 금융기관 + 그 외 금융 앱을 읽음 (이전 버전과 같은 동작) */
    val DEFAULT_ENABLED_IDS: Set<String> = ALL.map { it.id }.toSet() + OTHER_ID

    private val byId = ALL.associateBy { it.id }
    private val byPackageName = ALL.flatMap { inst -> inst.packageNames.map { it to inst } }.toMap()

    /** 긴 별칭부터 비교해야 "KB국민카드"가 "KB국민"(은행)보다 먼저 잡힘 */
    private val aliasesLongestFirst: List<Pair<String, FinancialInstitution>> =
        ALL.flatMap { inst -> inst.textAliases.map { it to inst } }.sortedByDescending { it.first.length }

    fun byId(id: String): FinancialInstitution? = byId[id]

    fun byPackage(packageName: String): FinancialInstitution? = byPackageName[packageName]

    /** 문자·알림 본문에 들어있는 금융기관 이름으로 판별 (못 찾으면 null) */
    fun detectFromText(text: String): FinancialInstitution? =
        aliasesLongestFirst.firstOrNull { (alias, _) -> text.contains(alias, ignoreCase = true) }?.second

    /** 목록에 없지만 이름으로 보아 금융·결제 앱으로 보이는 패키지 (그 외 금융 앱으로 처리) */
    fun looksLikeFinancialPackage(packageName: String): Boolean {
        val lower = packageName.lowercase()
        return FINANCIAL_PACKAGE_HINTS.any { lower.contains(it) }
    }

    private val FINANCIAL_PACKAGE_HINTS = listOf("bank", "card", "pay", "toss")
}
