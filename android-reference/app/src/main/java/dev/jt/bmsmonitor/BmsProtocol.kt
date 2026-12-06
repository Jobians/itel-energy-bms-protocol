package dev.jt.bmsmonitor

import java.util.UUID

object BmsProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("0000ff00-0000-1000-8000-00805f9b34fb")
    val NOTIFY_UUID: UUID = UUID.fromString("0000ff01-0000-1000-8000-00805f9b34fb")
    val WRITE_UUID: UUID = UUID.fromString("0000ff02-0000-1000-8000-00805f9b34fb")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    data class ProtocolFrame(
        val version: Int,
        val type: Int,
        val payload: ByteArray
    )

    data class Tlv(
        val command: Int,
        val value: ByteArray
    )

    data class BatteryStatus(
        val soc: Double,
        val totalVoltage: Double,
        val totalCurrent: Double,
        val remainingCapacity: Double,
        val fullCapacity: Double,
        val soh: Double,
        val cycleCount: Int,
        val designCapacity: Double,
        val maxCellVoltageMv: Int,
        val minCellVoltageMv: Int,
        val maxCellVoltagePosition: Int,
        val minCellVoltagePosition: Int,
        val maxCellTemperature: Double,
        val maxCellTemperaturePosition: Int,
        val minCellTemperature: Double,
        val minCellTemperaturePosition: Int,
        val maxCellVoltageDiffMv: Int,
        val maxCellTemperatureDiff: Double,
        val voltageDivisor: Double
    )

    data class TemperatureInfo(
        val sensors: List<Double>,
        val mosTemperature: Double?,
        val ambientTemperature: Double?,
        val balanceTemperature: Double?,
        val busbar1Temperature: Double?,
        val busbar2Temperature: Double?,
        val busbar3Temperature: Double?,
        val prechargeTemperature: Double?
    )

    data class DeviceInfo(
        val productId: String?,
        val serialNumber: String?,
        val brand: String?,
        val hardwareVersion: String?,
        val softwareVersion: String?,
        val protocolVersion: String?,
        val batteryCode: String?,
        val manufacturer: String?
    )

    fun buildReadFrame(command: Int, session: Int = 1): ByteArray {
        val payload = byteArrayOf(
            (command ushr 8).toByte(),
            command.toByte(),
            0,
            0
        )
        return buildFrame(payload, session)
    }

    fun buildWriteFrame(command: Int, value: ByteArray, session: Int = 1): ByteArray {
        require(value.size <= 0xFFFF) { "Write value is too large." }
        val payload = ByteArray(4 + value.size)
        payload[0] = (command ushr 8).toByte()
        payload[1] = command.toByte()
        payload[2] = (value.size ushr 8).toByte()
        payload[3] = value.size.toByte()
        value.copyInto(payload, 4)
        return buildFrame(payload, session)
    }

    private fun buildFrame(payload: ByteArray, session: Int): ByteArray {
        val frame = ByteArray(16 + payload.size)
        frame[0] = 0xAA.toByte()
        frame[1] = 0x55.toByte()
        frame[2] = 0x02
        frame[3] = 0x01
        frame[4] = 0x03
        frame[5] = 0x02
        frame[6] = (session ushr 8).toByte()
        frame[7] = session.toByte()
        frame[8] = 0x01
        frame[9] = 0x01
        frame[10] = (payload.size ushr 8).toByte()
        frame[11] = payload.size.toByte()
        payload.copyInto(frame, 12)
        val crc = crc16(frame, 0, 12 + payload.size)
        frame[12 + payload.size] = (crc ushr 8).toByte()
        frame[13 + payload.size] = crc.toByte()
        frame[14 + payload.size] = 0x55
        frame[15 + payload.size] = 0xAA.toByte()
        return frame
    }

    fun parseFrame(data: ByteArray): ProtocolFrame? {
        if (data.size < 16) return null
        if (data[0] != 0xAA.toByte() || data[1] != 0x55.toByte()) return null
        val version = u16(data, 2)
        val type = data[4].toInt() and 0xFF
        val payloadLength = u16(data, 10)
        if (data.size != 16 + payloadLength) return null
        val crcOffset = 12 + payloadLength
        val receivedCrc = u16(data, crcOffset)
        if (receivedCrc != crc16(data, 0, crcOffset)) return null
        if (data[crcOffset + 2] != 0x55.toByte() || data[crcOffset + 3] != 0xAA.toByte()) return null
        return ProtocolFrame(version, type, data.copyOfRange(12, crcOffset))
    }

    fun parseTlv(payload: ByteArray): List<Tlv> {
        val result = ArrayList<Tlv>()
        var offset = 0
        while (offset + 4 <= payload.size) {
            val command = u16(payload, offset)
            val length = u16(payload, offset + 2)
            offset += 4
            if (length < 0 || offset + length > payload.size) break
            result.add(Tlv(command, payload.copyOfRange(offset, offset + length)))
            offset += length
        }
        return result
    }

    fun parseBatteryStatus(value: ByteArray): BatteryStatus? {
        if (value.size < 34) return null
        val divisor = 100.0
        return BatteryStatus(
            soc = u16(value, 0) / 10.0,
            totalVoltage = u16(value, 2) / divisor,
            totalCurrent = i16(value, 4) / divisor,
            remainingCapacity = u16(value, 6) / 100.0,
            fullCapacity = u16(value, 8) / 100.0,
            soh = u16(value, 10) / 10.0,
            cycleCount = u16(value, 12),
            designCapacity = u16(value, 14) / 10.0,
            maxCellVoltageMv = u16(value, 18),
            minCellVoltageMv = u16(value, 20),
            maxCellVoltagePosition = value[22].toInt() and 0xFF,
            minCellVoltagePosition = value[23].toInt() and 0xFF,
            maxCellTemperature = u16(value, 24) / 10.0,
            maxCellTemperaturePosition = value[26].toInt() and 0xFF,
            minCellTemperature = u16(value, 27) / 10.0,
            minCellTemperaturePosition = value[29].toInt() and 0xFF,
            maxCellVoltageDiffMv = u16(value, 30),
            maxCellTemperatureDiff = u16(value, 32) / 10.0,
            voltageDivisor = divisor
        )
    }

    fun parseCellVoltages(value: ByteArray): List<Int>? {
        if (value.isEmpty()) return null
        val count = value[0].toInt() and 0xFF
        if (value.size < 1 + count * 2) return null
        val result = ArrayList<Int>(count)
        for (index in 0 until count) {
            result.add(u16(value, 1 + index * 2))
        }
        return result
    }

    fun parseTemperatureInfo(value: ByteArray): TemperatureInfo? {
        if (value.isEmpty()) return null
        val count = value[0].toInt() and 0xFF
        var offset = 1
        val sensors = ArrayList<Double>(count)
        repeat(count) {
            if (offset + 2 > value.size) return null
            sensors.add(i16(value, offset) / 10.0)
            offset += 2
        }
        val extras = ArrayList<Double>(7)
        repeat(7) {
            if (offset + 2 <= value.size) {
                extras.add(i16(value, offset) / 10.0)
                offset += 2
            }
        }
        return TemperatureInfo(
            sensors = sensors,
            mosTemperature = extras.getOrNull(0),
            ambientTemperature = extras.getOrNull(1),
            balanceTemperature = extras.getOrNull(2),
            busbar1Temperature = extras.getOrNull(3),
            busbar2Temperature = extras.getOrNull(4),
            busbar3Temperature = extras.getOrNull(5),
            prechargeTemperature = extras.getOrNull(6)
        )
    }

    fun parseDeviceInfo(value: ByteArray): DeviceInfo? {
        if (value.isEmpty()) return null
        val info = DeviceInfo(
            productId = stringField(value, 0, 32),
            serialNumber = stringField(value, 16, 72),
            brand = stringField(value, 36, 104),
            hardwareVersion = versionField(value, 52, 53),
            softwareVersion = versionField(value, 54, 55),
            protocolVersion = versionField(value, 56, 57),
            batteryCode = stringField(value, 58, 196),
            manufacturer = stringField(value, 98, 228)
        )
        val fields = listOf(
            info.productId,
            info.serialNumber,
            info.brand,
            info.hardwareVersion,
            info.softwareVersion,
            info.protocolVersion,
            info.batteryCode,
            info.manufacturer
        )
        return if (fields.all { it == null }) null else info
    }

    fun crc16(data: ByteArray, offset: Int, length: Int): Int {
        var crc = 0xFFFF
        val end = offset + length
        for (index in offset until end) {
            crc = crc xor ((data[index].toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) {
                    ((crc shl 1) xor 0x1021) and 0xFFFF
                } else {
                    (crc shl 1) and 0xFFFF
                }
            }
        }
        return crc
    }

    private fun stringField(data: ByteArray, start: Int, end: Int): String? {
        if (start >= data.size) return null
        val stop = minOf(end, data.size)
        var index = start
        while (index < stop && data[index] != 0.toByte()) index++
        if (index == start) return null
        return String(data, start, index - start, Charsets.UTF_8).trim().ifBlank { null }
    }

    private fun versionField(data: ByteArray, major: Int, minor: Int): String? {
        if (minor >= data.size) return null
        val high = data[major].toInt() and 0xFF
        val low = data[minor].toInt() and 0xFF
        if (high == 0 && low == 0) return null
        return "$high.$low"
    }

    private fun u16(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or
            (data[offset + 1].toInt() and 0xFF)
    }

    private fun i16(data: ByteArray, offset: Int): Int {
        return (((data[offset].toInt() and 0xFF) shl 8) or
            (data[offset + 1].toInt() and 0xFF)).toShort().toInt()
    }
}
