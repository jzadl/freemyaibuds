import Foundation

struct FrameMessage: Equatable {
    let sequence: Int
    let command: UInt8
    let type: UInt8
    let payload: Data
}

enum FrameCodec {
    static let headerSize = 5
    static let defaultFragmentSize = 15

    struct Encoded {
        let frames: [Data]
        let nextSequence: Int
    }

    static func encode(
        command: UInt8,
        payload: Data,
        startSequence: Int,
        type: UInt8 = CommandId.typeRequest,
        fragmentSize: Int = defaultFragmentSize
    ) throws -> Encoded {
        guard (1...3).contains(type) else { throw AppError.proto("Frame type out of range: \(type)") }
        guard (1...0xFF).contains(fragmentSize) else { throw AppError.proto("Fragment size out of range: \(fragmentSize)") }

        let total = payload.isEmpty ? 1 : (payload.count + fragmentSize - 1) / fragmentSize
        guard total <= 16 else { throw AppError.proto("Payload needs \(total) frames, maximum is 16") }

        var seq = startSequence & 0x0F
        var frames: [Data] = []
        frames.reserveCapacity(total)

        for index in 0..<total {
            let from = index * fragmentSize
            let to = min(payload.count, from + fragmentSize)
            let length = max(0, to - from)

            var frame = Data(capacity: headerSize + length)
            frame.append(UInt8(seq))
            frame.append(command)
            frame.append(type)
            frame.append(UInt8(((total - 1) << 4) | index))
            frame.append(UInt8(length))
            if length > 0 { frame.append(payload[from..<to]) }
            frames.append(frame)
            seq = (seq + 1) & 0x0F
        }
        return Encoded(frames: frames, nextSequence: seq)
    }
}

final class FrameAssembler {
    private struct Key: Hashable { let command: UInt8; let type: UInt8; let total: Int }

    private var residual = Data()
    private var expectedSeq = 0
    private var pendingKeys: [Key] = []
    private var pending: [Key: [Data?]] = [:]
    private static let maxPending = 16
    private static let maxResidual = 4096

    func offer(_ chunk: Data) -> [FrameMessage] {
        guard !chunk.isEmpty else { return [] }
        let buffer = residual.isEmpty ? chunk : (residual + chunk)
        var offset = 0
        var messages: [FrameMessage] = []

        while buffer.count - offset >= FrameCodec.headerSize {
            let seq = Int(buffer[offset]) & 0x0F
            let cmd = buffer[offset + 1]
            let type = buffer[offset + 2]
            let frag = Int(buffer[offset + 3])
            let total = (frag >> 4) + 1
            let index = frag & 0x0F

            let plausibleHere = isPlausible(command: cmd, type: type, total: total, index: index, receivingOnly: false)
            if !plausibleHere || seq != expectedSeq {
                if let exact = findReceiving(in: buffer, from: offset + 1, seq: expectedSeq) {
                    offset = exact
                    continue
                }
                if !plausibleHere {
                    if let anyReceiving = findReceiving(in: buffer, from: offset + 1, seq: nil) {
                        offset = anyReceiving
                        continue
                    }
                    offset += 1
                    continue
                }
            }

            let length = Int(buffer[offset + 4])
            if buffer.count - offset < FrameCodec.headerSize + length { break }

            let payloadStart = offset + FrameCodec.headerSize
            let payload = Data(buffer[payloadStart..<(payloadStart + length)])
            offset += FrameCodec.headerSize + length
            expectedSeq = (seq + 1) & 0x0F

            if total == 1 {
                messages.append(FrameMessage(sequence: seq, command: cmd, type: type, payload: payload))
                continue
            }

            let key = Key(command: cmd, type: type, total: total)
            var slots = pending[key] ?? {
                if pendingKeys.count >= Self.maxPending, let oldest = pendingKeys.first {
                    pendingKeys.removeFirst()
                    pending.removeValue(forKey: oldest)
                }
                pendingKeys.append(key)
                return Array<Data?>(repeating: nil, count: total)
            }()

            if index < slots.count { slots[index] = payload }
            pending[key] = slots

            if slots.allSatisfy({ $0 != nil }) {
                pending.removeValue(forKey: key)
                pendingKeys.removeAll { $0 == key }
                var merged = Data()
                for part in slots { if let part { merged.append(part) } }
                messages.append(FrameMessage(sequence: seq, command: cmd, type: type, payload: merged))
            }
        }

        residual = offset >= buffer.count ? Data() : Data(buffer[offset...])
        if residual.count > Self.maxResidual { residual = Data(); expectedSeq = 0 }
        return messages
    }

    func reset() { residual = Data(); expectedSeq = 0; pendingKeys.removeAll(); pending.removeAll() }

    private func isPlausible(command: UInt8, type: UInt8, total: Int, index: Int, receivingOnly: Bool) -> Bool {
        let typeOk = receivingOnly ? (type == 2 || type == 3) : (type >= 1 && type <= 3)
        guard typeOk, index < total else { return false }
        if index == 0 { return true }
        guard let slots = pending[Key(command: command, type: type, total: total)], index < slots.count else { return false }
        return slots[index] == nil
    }

    private func findReceiving(in buffer: Data, from: Int, seq: Int?) -> Int? {
        var pos = from
        while buffer.count - pos >= FrameCodec.headerSize {
            let candidateSeq = Int(buffer[pos]) & 0x0F
            let candidateCmd = buffer[pos + 1]
            let candidateType = buffer[pos + 2]
            let frag = Int(buffer[pos + 3])
            let total = (frag >> 4) + 1
            let index = frag & 0x0F
            if (seq == nil || candidateSeq == seq),
               isPlausible(command: candidateCmd, type: candidateType, total: total, index: index, receivingOnly: true) {
                return pos
            }
            pos += 1
        }
        return nil
    }
}
