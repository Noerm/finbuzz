package com.normans.financetracker.core.money

/** One active ISO 4217 currency as the app shows it. Symbols are fixed so every phone formats alike. */
data class CurrencyInfo(
    val code: String,
    val name: String,
    val symbol: String,
    val decimals: Int,
    val symbolAfterByDefault: Boolean,
)

/**
 * Static list of active ISO 4217 currencies (fund codes and withdrawn currencies left out).
 * Common currencies carry a curated symbol; the rest use their ISO code as the symbol.
 */
object CurrencyCatalog {
    /** Shown first in the picker (UI.md §6.1). */
    val pinnedCodes = listOf("MYR", "USD", "EUR", "GBP", "SGD", "JPY")

    const val FALLBACK_CODE = "MYR"

    // code|English name|decimal places|symbol (blank = use the code)|a = symbol after by default
    private val TABLE = """
AED|UAE dirham|2||
AFN|Afghan afghani|2|؋|
ALL|Albanian lek|2|L|
AMD|Armenian dram|2|֏|
AOA|Angolan kwanza|2|Kz|
ARS|Argentine peso|2|ARS|
AUD|Australian dollar|2|A$|
AWG|Aruban florin|2|ƒ|
AZN|Azerbaijani manat|2|₼|
BAM|Bosnia and Herzegovina convertible mark|2|KM|
BBD|Barbados dollar|2|Bds$|
BDT|Bangladeshi taka|2|৳|
BHD|Bahraini dinar|3|BD|
BIF|Burundian franc|0|FBu|
BMD|Bermudian dollar|2|BD$|
BND|Brunei dollar|2|B$|
BOB|Bolivian boliviano|2|Bs|
BRL|Brazilian real|2|R$|
BSD|Bahamian dollar|2|B$|
BTN|Bhutanese ngultrum|2|Nu.|
BWP|Botswana pula|2|P|
BYN|Belarusian ruble|2|Br|a
BZD|Belize dollar|2|BZ$|
CAD|Canadian dollar|2|C$|
CDF|Congolese franc|2|FC|
CHF|Swiss franc|2|CHF|
CLP|Chilean peso|0|CLP|
CNY|Chinese yuan|2|CN¥|
COP|Colombian peso|2|COL$|
CRC|Costa Rican colón|2|₡|
CUP|Cuban peso|2|CUP|
CVE|Cape Verdean escudo|2|Esc|
CZK|Czech koruna|2|Kč|a
DJF|Djiboutian franc|0|Fdj|
DKK|Danish krone|2|kr.|a
DOP|Dominican peso|2|RD$|
DZD|Algerian dinar|2|DA|
EGP|Egyptian pound|2|E£|
ERN|Eritrean nakfa|2|Nfk|
ETB|Ethiopian birr|2|Br|
EUR|Euro|2|€|a
FJD|Fiji dollar|2|FJ$|
FKP|Falkland Islands pound|2|FK£|
GBP|Pound sterling|2|£|
GEL|Georgian lari|2|₾|a
GHS|Ghanaian cedi|2|GH₵|
GIP|Gibraltar pound|2|£|
GMD|Gambian dalasi|2|D|
GNF|Guinean franc|0|FG|
GTQ|Guatemalan quetzal|2|Q|
GYD|Guyanese dollar|2|G$|
HKD|Hong Kong dollar|2|HK$|
HNL|Honduran lempira|2|L|
HTG|Haitian gourde|2|G|
HUF|Hungarian forint|2|Ft|a
IDR|Indonesian rupiah|2|Rp|
ILS|Israeli new shekel|2|₪|
INR|Indian rupee|2|₹|
IQD|Iraqi dinar|3|IQD|
IRR|Iranian rial|2|IRR|
ISK|Icelandic króna|0|kr|a
JMD|Jamaican dollar|2|J$|
JOD|Jordanian dinar|3|JD|
JPY|Japanese yen|0|¥|
KES|Kenyan shilling|2|KSh|
KGS|Kyrgyzstani som|2|som|a
KHR|Cambodian riel|2|៛|a
KMF|Comorian franc|0|CF|
KPW|North Korean won|2|₩|
KRW|South Korean won|0|₩|
KWD|Kuwaiti dinar|3|KD|
KYD|Cayman Islands dollar|2|CI$|
KZT|Kazakhstani tenge|2|₸|a
LAK|Lao kip|2|₭|
LBP|Lebanese pound|2|LBP|
LKR|Sri Lankan rupee|2|Rs|
LRD|Liberian dollar|2|L$|
LSL|Lesotho loti|2|L|
LYD|Libyan dinar|3|LD|
MAD|Moroccan dirham|2|MAD|
MDL|Moldovan leu|2|L|a
MGA|Malagasy ariary|2|Ar|
MKD|Macedonian denar|2|den|a
MMK|Myanmar kyat|2|K|
MNT|Mongolian tögrög|2|₮|
MOP|Macanese pataca|2|MOP$|
MRU|Mauritanian ouguiya|2|UM|
MUR|Mauritian rupee|2|Rs|
MVR|Maldivian rufiyaa|2|Rf|
MWK|Malawian kwacha|2|MK|
MXN|Mexican peso|2|MX$|
MYR|Malaysian ringgit|2|RM|
MZN|Mozambican metical|2|MT|
NAD|Namibian dollar|2|N$|
NGN|Nigerian naira|2|₦|
NIO|Nicaraguan córdoba|2|C$|
NOK|Norwegian krone|2|kr|a
NPR|Nepalese rupee|2|Rs|
NZD|New Zealand dollar|2|NZ$|
OMR|Omani rial|3|OMR|
PAB|Panamanian balboa|2|B/.|
PEN|Peruvian sol|2|S/|
PGK|Papua New Guinean kina|2|K|
PHP|Philippine peso|2|₱|
PKR|Pakistani rupee|2|Rs|
PLN|Polish złoty|2|zł|a
PYG|Paraguayan guaraní|0|₲|
QAR|Qatari riyal|2|QR|
RON|Romanian leu|2|lei|a
RSD|Serbian dinar|2|RSD|a
RUB|Russian ruble|2|₽|a
RWF|Rwandan franc|0|FRw|
SAR|Saudi riyal|2|SAR|
SBD|Solomon Islands dollar|2|SI$|
SCR|Seychelles rupee|2|SR|
SDG|Sudanese pound|2|SDG|
SEK|Swedish krona|2|kr|a
SGD|Singapore dollar|2|S$|
SHP|Saint Helena pound|2|£|
SLE|Sierra Leonean leone|2|Le|
SOS|Somali shilling|2|Sh|
SRD|Surinamese dollar|2|Sr$|
SSP|South Sudanese pound|2|SSP|
STN|São Tomé and Príncipe dobra|2|Db|
SVC|Salvadoran colón|2|₡|
SYP|Syrian pound|2|SYP|
SZL|Swazi lilangeni|2|E|
THB|Thai baht|2|฿|
TJS|Tajikistani somoni|2|SM|
TMT|Turkmenistan manat|2|m|
TND|Tunisian dinar|3|DT|
TOP|Tongan paʻanga|2|T$|
TRY|Turkish lira|2|₺|
TTD|Trinidad and Tobago dollar|2|TT$|
TWD|New Taiwan dollar|2|NT$|
TZS|Tanzanian shilling|2|TSh|
UAH|Ukrainian hryvnia|2|₴|a
UGX|Ugandan shilling|0|USh|
USD|United States dollar|2|$|
UYU|Uruguayan peso|2|${'$'}U|
UZS|Uzbekistani sum|2|soʻm|a
VES|Venezuelan bolívar|2|Bs.|
VND|Vietnamese đồng|0|₫|a
VUV|Vanuatu vatu|0|VT|
WST|Samoan tālā|2|WS$|
XAF|Central African CFA franc|0|FCFA|a
XCD|East Caribbean dollar|2|EC$|
XCG|Caribbean guilder|2|Cg|
XOF|West African CFA franc|0|CFA|a
XPF|CFP franc|0|CFPF|a
YER|Yemeni rial|2|YER|
ZAR|South African rand|2|R|
ZMW|Zambian kwacha|2|ZK|
ZWG|Zimbabwe Gold|2|ZiG|
"""

    val all: List<CurrencyInfo> = TABLE.trim().lines().map { line ->
        val parts = line.split('|')
        CurrencyInfo(
            code = parts[0],
            name = parts[1],
            decimals = parts[2].toInt(),
            symbol = parts[3].ifBlank { parts[0] },
            symbolAfterByDefault = parts[4] == "a",
        )
    }

    private val byCode: Map<String, CurrencyInfo> = all.associateBy { it.code }

    fun find(code: String?): CurrencyInfo? = code?.let { byCode[it.uppercase()] }

    /** The currency for [code], or MYR when the code is unknown. Never throws. */
    fun get(code: String?): CurrencyInfo = find(code) ?: byCode.getValue(FALLBACK_CODE)

    /** Pinned currencies first, then the rest A–Z by code (UI.md §6.1). */
    fun pickerOrder(): List<CurrencyInfo> {
        val pinned = pinnedCodes.map { byCode.getValue(it) }
        return pinned + all.filter { it.code !in pinnedCodes }.sortedBy { it.code }
    }

    /** Case-insensitive match on code or name. */
    fun search(query: String): List<CurrencyInfo> {
        val q = query.trim()
        if (q.isEmpty()) return pickerOrder()
        return pickerOrder().filter { it.code.contains(q, ignoreCase = true) || it.name.contains(q, ignoreCase = true) }
    }
}
