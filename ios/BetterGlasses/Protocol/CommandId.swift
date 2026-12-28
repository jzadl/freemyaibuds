import Foundation

enum CommandId {
    static let devicePower: UInt8 = 0x01
    static let firmwareVersion: UInt8 = 0x02
    static let volume: UInt8 = 0x06
    static let multipointStatus: UInt8 = 0x19
    static let multipointInfo: UInt8 = 0x1A
    static let multipointEvent: UInt8 = 0x1B
    static let factoryReset: UInt8 = 0x24
    static let deviceInfo: UInt8 = 0x27
    static let clearPairRecord: UInt8 = 0x2F
    static let multipointEnable: UInt8 = 0x33
    static let bindSk: UInt8 = 0x80
    static let bindSkNotify: UInt8 = 0x81
    static let rebindSk: UInt8 = 0x82
    static let unbindSk: UInt8 = 0x83
    static let glassSn: UInt8 = 0x85
    static let glassModel: UInt8 = 0x86
    static let authorizationInfo: UInt8 = 0x8B
    static let coprocessorInfo: UInt8 = 0xE0
    static let takePhoto: UInt8 = 0xE1
    static let cameraOff: UInt8 = 0xE2
    static let startVideo: UInt8 = 0xE4
    static let setWifiConfig: UInt8 = 0xE6
    static let wifiFileAddress: UInt8 = 0xE7
    static let stream: UInt8 = 0xE8
    static let deleteFile: UInt8 = 0xEB
    static let wifiInfo: UInt8 = 0xEC
    static let tryStartOta: UInt8 = 0xED
    static let rtspUrl: UInt8 = 0xEF
    static let wifiDirectAddress: UInt8 = 0xF2
    static let retryAuth: UInt8 = 0xF4
    static let setConfig: UInt8 = 0xF7
    static let pushText: UInt8 = 0xFA
    static let glassControl: UInt8 = 0xFB

    static let typeRequest: UInt8 = 1
    static let typeResponse: UInt8 = 2
    static let typeNotification: UInt8 = 3
    static let blocked: Set<UInt8> = [factoryReset, clearPairRecord, tryStartOta]
}

enum ConfigKey {
    static let battery: UInt8 = 0x01
    static let firmware: UInt8 = 0x02
    static let volume: UInt8 = 0x06
    static let videoLimit: UInt8 = 0x82
    static let audioLimit: UInt8 = 0x83
    static let serial: UInt8 = 0x85
    static let model: UInt8 = 0x86
    static let authorization: UInt8 = 0x8B
    static let brightness: UInt8 = 0x8C
    static let volumeLevel: UInt8 = 0x8E
    static let resolution: UInt8 = 0x93
    static let screenSwitch: UInt8 = 0x9A
    static let wifiSupported: UInt8 = 0xA3
}
