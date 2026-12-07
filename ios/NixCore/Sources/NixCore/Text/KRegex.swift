import Foundation

/// Résultat d'une recherche : texte trouvé, groupes (chaîne vide pour un groupe absent, comme en Kotlin) et position.
public struct KMatch {
    public let value: String
    public let groupValues: [String]
    /// Position du texte trouvé dans la chaîne d'origine.
    public let range: Range<String.Index>
}

/// Expression régulière à la façon de `kotlin.text.Regex` (moteur ICU de Foundation, comme Java pour l'essentiel) :
/// les règles du module Kotlin `core` sont reprises telles quelles.
public final class KRegex: @unchecked Sendable {
    public let pattern: String
    private let regex: NSRegularExpression

    public init(_ pattern: String, ignoreCase: Bool = false) {
        self.pattern = pattern
        var options: NSRegularExpression.Options = []
        if ignoreCase { options.insert(.caseInsensitive) }
        do {
            regex = try NSRegularExpression(pattern: pattern, options: options)
        } catch {
            fatalError("Expression régulière invalide : \(pattern) (\(error))")
        }
    }

    public static func escape(_ text: String) -> String { NSRegularExpression.escapedPattern(for: text) }

    private func nsRange(_ text: String) -> NSRange { NSRange(text.startIndex..<text.endIndex, in: text) }

    private func makeMatch(_ result: NSTextCheckingResult, in text: String) -> KMatch {
        var groups: [String] = []
        groups.reserveCapacity(result.numberOfRanges)
        for index in 0..<result.numberOfRanges {
            let range = result.range(at: index)
            if range.location == NSNotFound {
                groups.append("")
            } else if let swiftRange = Range(range, in: text) {
                groups.append(String(text[swiftRange]))
            } else {
                groups.append("")
            }
        }
        let whole = Range(result.range, in: text) ?? text.startIndex..<text.startIndex
        return KMatch(value: groups.first ?? "", groupValues: groups, range: whole)
    }

    public func containsMatchIn(_ text: String) -> Bool {
        regex.firstMatch(in: text, options: [], range: nsRange(text)) != nil
    }

    public func find(_ text: String) -> KMatch? {
        guard let result = regex.firstMatch(in: text, options: [], range: nsRange(text)) else { return nil }
        return makeMatch(result, in: text)
    }

    /// Recherche à partir de [start] (position dans le texte).
    public func find(_ text: String, from start: String.Index) -> KMatch? {
        let range = NSRange(start..<text.endIndex, in: text)
        guard let result = regex.firstMatch(in: text, options: [], range: range) else { return nil }
        return makeMatch(result, in: text)
    }

    public func findAll(_ text: String) -> [KMatch] {
        regex.matches(in: text, options: [], range: nsRange(text)).map { makeMatch($0, in: text) }
    }

    /// Le texte entier correspond.
    public func matches(_ text: String) -> Bool { matchEntire(text) != nil }

    public func matchEntire(_ text: String) -> KMatch? {
        let whole = nsRange(text)
        guard let result = regex.firstMatch(in: text, options: [.anchored], range: whole) else { return nil }
        // Recherche ancrée au début : la correspondance doit aussi aller jusqu'au bout. Sinon, un essai avec une fin forcée.
        if result.range.length == whole.length { return makeMatch(result, in: text) }
        guard let full = try? NSRegularExpression(pattern: "(?:\(pattern))\\z", options: regex.options),
              let anchored = full.firstMatch(in: text, options: [.anchored], range: whole) else { return nil }
        return makeMatch(anchored, in: text)
    }

    /// Remplacement avec `$1`… comme en Kotlin.
    public func replace(_ text: String, _ template: String) -> String {
        regex.stringByReplacingMatches(in: text, options: [], range: nsRange(text), withTemplate: template)
    }

    public func replaceFirst(_ text: String, _ template: String) -> String {
        guard let result = regex.firstMatch(in: text, options: [], range: nsRange(text)),
              let range = Range(result.range, in: text) else { return text }
        let replacement = regex.replacementString(for: result, in: text, offset: 0, template: template)
        return text.replacingCharacters(in: range, with: replacement)
    }

    public func replace(_ text: String, _ transform: (KMatch) -> String) -> String {
        let results = regex.matches(in: text, options: [], range: nsRange(text))
        if results.isEmpty { return text }
        var output = ""
        var cursor = text.startIndex
        for result in results {
            let match = makeMatch(result, in: text)
            output += text[cursor..<match.range.lowerBound]
            output += transform(match)
            cursor = match.range.upperBound
        }
        output += text[cursor...]
        return output
    }

    /// Découpe comme `String.split(Regex)` de Kotlin : parties vides gardées.
    public func split(_ text: String) -> [String] {
        let results = regex.matches(in: text, options: [], range: nsRange(text))
        if results.isEmpty { return [text] }
        var parts: [String] = []
        var cursor = text.startIndex
        for result in results {
            guard let range = Range(result.range, in: text) else { continue }
            // Correspondance vide au tout début : Kotlin ne crée pas de partie vide en tête pour elle.
            if range.isEmpty && range.lowerBound == text.startIndex { continue }
            if range.isEmpty && range.lowerBound == text.endIndex { continue }
            parts.append(String(text[cursor..<range.lowerBound]))
            cursor = range.upperBound
        }
        parts.append(String(text[cursor...]))
        return parts
    }
}
