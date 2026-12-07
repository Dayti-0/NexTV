import Foundation
#if canImport(Compression)
import Compression
#endif

public enum GunzipError: Error {
    case notGzip
    case corrupted
    case unavailable
}

/// Décompression des guides `.xml.gz`, d'un fichier à un autre, par morceaux (jamais tout en mémoire).
public enum Gunzip {

    /// Le contenu commence par la signature gzip (1f 8b).
    public static func isGzip(_ url: URL) -> Bool {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return false }
        defer { try? handle.close() }
        let head = handle.readData(ofLength: 2)
        return head.count == 2 && head[head.startIndex] == 0x1f && head[head.startIndex + 1] == 0x8b
    }

    /// Décompresse [source] dans [destination] (remplacé s'il existe).
    public static func decompress(_ source: URL, to destination: URL) throws {
        #if canImport(Compression)
        let input = try FileHandle(forReadingFrom: source)
        defer { try? input.close() }
        FileManager.default.createFile(atPath: destination.path, contents: nil)
        let output = try FileHandle(forWritingTo: destination)
        defer { try? output.close() }

        // En-tête gzip (RFC 1952) : signature, méthode 8 (deflate), drapeaux, puis champs facultatifs.
        var pending = input.readData(ofLength: 64 * 1024)
        guard pending.count >= 10, pending[pending.startIndex] == 0x1f, pending[pending.startIndex + 1] == 0x8b,
              pending[pending.startIndex + 2] == 8 else { throw GunzipError.notGzip }
        let flags = pending[pending.startIndex + 3]
        var offset = 10
        func byte(_ index: Int) throws -> UInt8 {
            guard index < pending.count else { throw GunzipError.corrupted }
            return pending[pending.startIndex + index]
        }
        if flags & 0x04 != 0 {
            let length = Int(try byte(offset)) | (Int(try byte(offset + 1)) << 8)
            offset += 2 + length
        }
        if flags & 0x08 != 0 { while try byte(offset) != 0 { offset += 1 }; offset += 1 }
        if flags & 0x10 != 0 { while try byte(offset) != 0 { offset += 1 }; offset += 1 }
        if flags & 0x02 != 0 { offset += 2 }
        pending = pending.subdata(in: (pending.startIndex + offset)..<pending.endIndex)

        // Corps deflate brut : COMPRESSION_ZLIB d'Apple attend justement du deflate sans en-tête zlib.
        let bufferSize = 256 * 1024
        let destinationBuffer = UnsafeMutablePointer<UInt8>.allocate(capacity: bufferSize)
        defer { destinationBuffer.deallocate() }
        let streamPointer = UnsafeMutablePointer<compression_stream>.allocate(capacity: 1)
        defer { streamPointer.deallocate() }
        guard compression_stream_init(streamPointer, COMPRESSION_STREAM_DECODE, COMPRESSION_ZLIB) == COMPRESSION_STATUS_OK else {
            throw GunzipError.unavailable
        }
        defer { compression_stream_destroy(streamPointer) }

        var finished = false
        var endOfInput = false
        while !finished {
            if pending.isEmpty && !endOfInput {
                pending = input.readData(ofLength: 256 * 1024)
                if pending.isEmpty { endOfInput = true }
            }
            let status: compression_status = pending.withUnsafeBytes { raw -> compression_status in
                let base = raw.bindMemory(to: UInt8.self).baseAddress
                streamPointer.pointee.src_ptr = base ?? UnsafePointer<UInt8>(destinationBuffer)
                streamPointer.pointee.src_size = pending.count
                streamPointer.pointee.dst_ptr = destinationBuffer
                streamPointer.pointee.dst_size = bufferSize
                let flags = endOfInput ? Int32(COMPRESSION_STREAM_FINALIZE.rawValue) : 0
                let result = compression_stream_process(streamPointer, flags)
                return result
            }
            let consumed = pending.count - streamPointer.pointee.src_size
            pending = consumed > 0 ? pending.subdata(in: (pending.startIndex + consumed)..<pending.endIndex) : pending
            let produced = bufferSize - streamPointer.pointee.dst_size
            if produced > 0 { output.write(Data(bytes: destinationBuffer, count: produced)) }
            switch status {
            case COMPRESSION_STATUS_END:
                finished = true
            case COMPRESSION_STATUS_OK:
                if endOfInput && produced == 0 && consumed == 0 { finished = true }
            default:
                throw GunzipError.corrupted
            }
        }
        #else
        throw GunzipError.unavailable
        #endif
    }
}
