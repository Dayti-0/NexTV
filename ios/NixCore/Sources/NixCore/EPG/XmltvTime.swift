import Foundation

/// Horodatages XMLTV `AAAAMMJJhhmmss ±hhmm` (composantes finales facultatives, décalage collé, absent, `Z`, `UTC`, `GMT`).
public enum XmltvTime {

    /// Millisecondes depuis 1970 (UTC), ou `nil` si la valeur est invalide.
    public static func parse(_ value: String?) -> Int64? {
        guard let text = value?.trimmedK() else { return nil }
        let chars = Array(text)
        var i = 0
        while i < chars.count && chars[i].isAsciiDigit { i += 1 }
        if i < 8 || i > 14 { return nil }
        let digits = Array(String(chars[0..<i]).padding(toLength: 14, withPad: "0", startingAt: 0))
        while i < chars.count && chars[i].isWhitespaceK { i += 1 }
        var offsetSeconds = 0
        let rest = String(chars[i...])
        let upper = rest.uppercased()
        if rest.isEmpty || upper == "Z" || upper == "UTC" || upper == "GMT" {
            // UTC.
        } else if rest.first == "+" || rest.first == "-" {
            var zone = Array(rest.dropFirst())
            if zone.count == 5 && zone[2] == ":" { zone.remove(at: 2) }
            if zone.count != 4 || !zone.allSatisfy({ $0.isAsciiDigit }) { return nil }
            let hours = Int(String(zone[0..<2]))!
            let minutes = Int(String(zone[2..<4]))!
            if hours > 14 || minutes > 59 { return nil }
            offsetSeconds = (hours * 3600 + minutes * 60) * (rest.first == "-" ? -1 : 1)
        } else {
            return nil
        }
        func number(_ from: Int, _ to: Int) -> Int { Int(String(digits[from..<to]))! }
        let year = number(0, 4), month = number(4, 6), day = number(6, 8)
        let hour = number(8, 10), minute = number(10, 12), second = number(12, 14)
        if !(1...12).contains(month) || !(1...31).contains(day) || hour > 23 || minute > 59 || second > 60 { return nil }
        let epochSeconds = daysFromCivil(year, month, day) * 86_400 + Int64(hour * 3600 + minute * 60 + second - offsetSeconds)
        return epochSeconds * 1000
    }

    /// Nombre de jours depuis le 1970-01-01 (algorithme de H. Hinnant).
    private static func daysFromCivil(_ year: Int, _ month: Int, _ day: Int) -> Int64 {
        let y = Int64(month <= 2 ? year - 1 : year)
        let era = (y >= 0 ? y : y - 399) / 400
        let yoe = y - era * 400
        let mp = Int64((month + 9) % 12)
        let doy = (153 * mp + 2) / 5 + Int64(day) - 1
        let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }
}

/// Textes du guide sans la mise en forme HTML que certaines sources y laissent. Reprise de `GuideText`.
public enum GuideText {
    private static let TAG = KRegex(
        "</?(p|br|span|div|b|i|u|s|em|strong|font|a|small|big|sup|sub|ul|ol|li|h[1-6]|center|blockquote|hr)\\b[^<>]*>",
        ignoreCase: true
    )
    private static let LINE_BREAK = KRegex("^</?(p|br|div|li|ul|ol|h[1-6]|blockquote|hr)\\b", ignoreCase: true)
    private static let ENTITY = KRegex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z][a-zA-Z0-9]{1,7});")
    private static let NAMED: [String: String] = [
        "amp": "&", "lt": "<", "gt": ">", "quot": "\"", "apos": "'", "nbsp": " ",
        "laquo": "«", "raquo": "»", "hellip": "…", "ndash": "–", "mdash": "—", "rsquo": "’", "lsquo": "‘",
        "rdquo": "”", "ldquo": "“", "deg": "°", "euro": "€", "oelig": "œ", "OElig": "Œ",
        "eacute": "é", "egrave": "è", "ecirc": "ê", "euml": "ë", "agrave": "à", "acirc": "â", "ccedil": "ç",
        "icirc": "î", "iuml": "ï", "ocirc": "ô", "ugrave": "ù", "ucirc": "û", "uuml": "ü",
        "Eacute": "É", "Egrave": "È", "Ecirc": "Ê", "Agrave": "À", "Ccedil": "Ç",
    ]
    private static let SPACES = KRegex("[ \\t\\u00A0]+")
    private static let LINES = KRegex(" ?\\n[ \\n]*")

    public static func clean(_ text: String) -> String {
        if !text.contains("<") && !text.contains("&") { return text }
        let decoded = ENTITY.replace(text) { decode($0.groupValues[1]) ?? $0.value }
        let plain = TAG.replace(decoded) { LINE_BREAK.containsMatchIn($0.value) ? "\n" : "" }
        return LINES.replace(SPACES.replace(plain, " "), "\n").trimmedK()
    }

    private static func decode(_ entity: String) -> String? {
        if !entity.hasPrefix("#") { return NAMED[entity] }
        let chars = Array(entity)
        let code: Int?
        if chars.count > 1 && (chars[1] == "x" || chars[1] == "X") {
            code = Int(String(chars[2...]), radix: 16)
        } else {
            code = Int(String(chars[1...]))
        }
        guard let code = code else { return nil }
        if code == 10 { return "\n" }
        if code == 9 || code == 13 { return " " }
        if (128...159).contains(code) {
            let bytes = [UInt8(code)]
            return String(bytes: bytes, encoding: .windowsCP1252)
        }
        if code < 32 { return nil }
        guard let scalar = Unicode.Scalar(code) else { return nil }
        return String(Character(scalar))
    }
}
