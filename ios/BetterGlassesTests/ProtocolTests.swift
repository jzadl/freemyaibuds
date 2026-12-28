import XCTest
@testable import BetterGlasses

final class ProtocolTests: XCTestCase {
    func testEmptyPayloadProducesSingleHeaderFrame() throws {
        let encoded = try FrameCodec.encode(command: 0x27, payload: Data(), startSequence: 3)
        XCTAssertEqual(encoded.frames.count, 1)
        XCTAssertEqual(encoded.frames[0], Data([3, 0x27, CommandId.typeRequest, 0, 0]))
        XCTAssertEqual(encoded.nextSequence, 4)
    }

    func testFragmentationAndSequenceWrap() throws {
        let encoded = try FrameCodec.encode(command: 0x01, payload: Data(repeating: 1, count: 45), startSequence: 15)
        XCTAssertEqual(encoded.frames.count, 3)
        XCTAssertEqual(encoded.frames[0][0], 15)
        XCTAssertEqual(encoded.frames[1][0], 0)
        XCTAssertEqual(encoded.frames[2][0], 1)
        XCTAssertEqual(encoded.nextSequence, 2)
    }

    func testAssemblerResyncsPastForeignPacket() throws {
        let foreign = Data([0x55, 0xAA, 0x00, 0x00, 0x06, 0x10, 0x00, 0xF0, 0x60, 0x00, 0x00, 0xA5, 0x5A])
        let frame = try FrameCodec.encode(command: 0xE6, payload: Data([0]), startSequence: 3, type: CommandId.typeResponse).frames[0]
        let next = try FrameCodec.encode(command: 0x27, payload: Data([9, 9]), startSequence: 4, type: CommandId.typeResponse).frames[0]

        let messages = FrameAssembler().offer(foreign + frame + next)
        XCTAssertEqual(messages.count, 2)
        XCTAssertEqual(messages[0].command, 0xE6)
        XCTAssertEqual(messages[1].command, 0x27)
    }

    func testTlvRoundTrip() {
        let decoded = Tlv.decode(Tlv.encode([(0x01, Data([42])), (0x02, Data())]))
        XCTAssertEqual(decoded[0x01], Data([42]))
        XCTAssertEqual(decoded[0x02], Data())
    }

    func testDeviceInfoBinaryFirmwareAndVolumeFallback() {
        let payload = Tlv.encode([
            (ConfigKey.battery, Data([85])),
            (ConfigKey.firmware, Data([1, 0, 1, 0])),
            (ConfigKey.volumeLevel, Data([42])),
        ])
        let snapshot = Payloads.parseDeviceInfo(payload, previous: DeviceSnapshot())
        XCTAssertEqual(snapshot.batteryPercent, 85)
        XCTAssertEqual(snapshot.firmware, "1.0.1")
        XCTAssertEqual(snapshot.volume?.media, 42)
    }

    func testEndpointNormalization() {
        XCTAssertEqual(EndpointNormalizer.rtspUrl("192.168.49.1:8554/live"), "rtsp://192.168.49.1:8554/live")
        XCTAssertEqual(EndpointNormalizer.httpBase("192.168.49.1/files"), "http://192.168.49.1:8080/files")
        XCTAssertNil(EndpointNormalizer.rtspUrl("http://host/live"))
    }

    func testCatalogParserHandlesJsonAndPlainLines() {
        XCTAssertEqual(MediaCatalogParser.parse(#"["a.mp4","b.jpg"]"#), ["a.mp4", "b.jpg"])
        XCTAssertEqual(MediaCatalogParser.parse("media.config\nclip.mp4\n# comment\n"), ["clip.mp4"])
    }
}
