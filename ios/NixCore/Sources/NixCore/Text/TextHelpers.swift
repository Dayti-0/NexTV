import Foundation

// Petites fonctions de texte de Kotlin reprises à l'identique, pour que les règles portées gardent leur sens.

public enum TextFold {
    /// Sans accents (décomposition NFD puis retrait des marques non espaçantes), comme `Normalizer` + `\p{Mn}`.
    public static func removeMarks(_ text: String) -> String {
        if text.utf8.allSatisfy({ $0 < 0x80 }) { return text }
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
    func trimmedK() -> String { trimmingCharacters(in: .whitespacesAndNewlines) }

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

    func ifBlank(_ fallback: @autoclosure () -> String) -> String {
        trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? fallback() : self
    }

    var isBlank: Bool { trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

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
