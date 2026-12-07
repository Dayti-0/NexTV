import Foundation

// Petites fonctions de texte de Kotlin reprises à l'identique, pour que les règles portées gardent leur sens.

public enum TextFold {
    /// Sans accents (décomposition NFD puis retrait des marques non espaçantes), comme `Normalizer` + `\p{Mn}`.
    public static func removeMarks(_ text: String) -> String {
        if text.utf8.allSatisfy({ $0 < 0x80 }) { return text }
        // Lettres latines courantes (« é », « Ç », « œ » reste « œ ») : table toute faite, bien plus rapide que la
        // décomposition (appelée pour chaque mot de chaque entrée de la playlist).
        var fast = String.UnicodeScalarView()
        var complete = true
        for scalar in text.unicodeScalars {
            if scalar.value < 0x80 {
                fast.append(scalar)
            } else if let base = LATIN_BASES[scalar.value] {
                fast.append(contentsOf: base.unicodeScalars)
            } else if (0x300...0x36F).contains(scalar.value) {
                continue
            } else if scalar.value < 0x250 {
                fast.append(scalar)
            } else {
                complete = false
                break
            }
        }
        if complete { return String(fast) }
        return slowRemoveMarks(text)
    }

    /// Lettres latines accentuées (U+00C0 à U+024F) et leur lettre sans accent, tirées de leur décomposition.
    private static let LATIN_BASES: [UInt32: String] = {
        var table: [UInt32: String] = [:]
        for value in UInt32(0xC0)...UInt32(0x24F) {
            guard let scalar = Unicode.Scalar(value) else { continue }
            let decomposed = String(scalar).decomposedStringWithCanonicalMapping
            var base = String.UnicodeScalarView()
            for part in decomposed.unicodeScalars where part.properties.generalCategory != .nonspacingMark { base.append(part) }
            let plain = String(base)
            if plain != String(scalar) { table[value] = plain }
        }
        return table
    }()

    private static func slowRemoveMarks(_ text: String) -> String {
        let decomposed = text.decomposedStringWithCanonicalMapping
        var scalars = String.UnicodeScalarView()
        for scalar in decomposed.unicodeScalars where scalar.properties.generalCategory != .nonspacingMark {
            scalars.append(scalar)
        }
        return String(scalars)
    }

    /// Minuscules sans accents.
    public static func fold(_ text: String) -> String { removeMarks(text.lowercased()) }
}

extension Character {
    /// Chiffre décimal (`Char.isDigit` de Kotlin).
    var isDigitK: Bool {
        unicodeScalars.count == 1 && unicodeScalars.first!.properties.generalCategory == .decimalNumber
    }

    /// Lettre (`Char.isLetter`).
    var isLetterK: Bool { isLetter }

    var isLetterOrDigitK: Bool { isLetterK || isDigitK }

    var isLowerCaseK: Bool { isLowercase }

    var isWhitespaceK: Bool { isWhitespace }

    var isAsciiDigit: Bool { asciiValue.map { $0 >= 48 && $0 <= 57 } ?? false }
}

extension String {
    /// `trim()` de Kotlin (espaces et fins de ligne aux deux bouts), sans passer par NSString (lent hors d'Apple).
    func trimmedK() -> String {
        guard let first = firstIndex(where: { !$0.isWhitespace }) else { return "" }
        let last = lastIndex(where: { !$0.isWhitespace })!
        if first == startIndex && index(after: last) == endIndex { return self }
        return String(self[first...last])
    }

    /// `trim(vararg chars)` de Kotlin.
    func trimChars(_ chars: Set<Character>) -> String {
        var start = startIndex
        var end = endIndex
        while start < end, chars.contains(self[start]) { start = index(after: start) }
        while end > start {
            let before = index(before: end)
            if chars.contains(self[before]) { end = before } else { break }
        }
        return String(self[start..<end])
    }

    func trimStartChars(_ chars: Set<Character>) -> String {
        var start = startIndex
        while start < endIndex, chars.contains(self[start]) { start = index(after: start) }
        return String(self[start...])
    }

    func trimEndChars(_ chars: Set<Character>) -> String {
        var end = endIndex
        while end > startIndex {
            let before = index(before: end)
            if chars.contains(self[before]) { end = before } else { break }
        }
        return String(self[..<end])
    }

    func ifEmpty(_ fallback: @autoclosure () -> String) -> String { isEmpty ? fallback() : self }

    func ifBlank(_ fallback: @autoclosure () -> String) -> String { isBlank ? fallback() : self }

    var isBlank: Bool { allSatisfy { $0.isWhitespace } }

    func substringBefore(_ delimiter: Character) -> String {
        guard let index = firstIndex(of: delimiter) else { return self }
        return String(self[..<index])
    }

    func substringBefore(_ delimiter: String) -> String {
        guard let range = range(of: delimiter) else { return self }
        return String(self[..<range.lowerBound])
    }

    func substringAfter(_ delimiter: Character, missing: String? = nil) -> String {
        guard let index = firstIndex(of: delimiter) else { return missing ?? self }
        return String(self[self.index(after: index)...])
    }

    func substringAfterLast(_ delimiter: Character, missing: String? = nil) -> String {
        guard let index = lastIndex(of: delimiter) else { return missing ?? self }
        return String(self[self.index(after: index)...])
    }

    func substringBeforeLast(_ delimiter: Character, missing: String? = nil) -> String {
        guard let index = lastIndex(of: delimiter) else { return missing ?? self }
        return String(self[..<index])
    }

    func removePrefixK(_ prefix: String) -> String { hasPrefix(prefix) ? String(dropFirst(prefix.count)) : self }

    func removeSuffixK(_ suffix: String) -> String { hasSuffix(suffix) ? String(dropLast(suffix.count)) : self }

    func startsWithIgnoringCase(_ prefix: String) -> Bool {
        guard count >= prefix.count else { return false }
        return self.prefix(prefix.count).lowercased() == prefix.lowercased()
    }

    /// `String.split(char)` de Kotlin : parties vides gardées.
    func splitK(_ separator: Character) -> [String] {
        split(separator: separator, omittingEmptySubsequences: false).map(String.init)
    }

    func containsIgnoringCase(_ other: String) -> Bool { range(of: other, options: .caseInsensitive) != nil }

    /// Majuscule au premier caractère (`replaceFirstChar { it.titlecase() }`).
    func capitalizedFirst() -> String {
        guard let first = first else { return self }
        return String(first).uppercased() + dropFirst()
    }
}

extension Array {
    /// `windowed(size)` de Kotlin (pas de 1, fenêtres complètes seulement).
    func windowedK(_ size: Int) -> [[Element]] {
        guard size > 0, count >= size else { return [] }
        return (0...(count - size)).map { Array(self[$0..<($0 + size)]) }
    }
}
