package xyz.x91m0n.sne.nfc

import android.nfc.cardemulation.HostApduService
import android.os.Bundle

class SneCardService : HostApduService() {
    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray =
        byteArrayOf(0x90.toByte(), 0x00.toByte())

    override fun onDeactivated(reason: Int) = Unit
}
