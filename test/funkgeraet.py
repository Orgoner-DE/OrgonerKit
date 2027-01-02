"""Virtueller Bluetooth-Lautsprecher fuer den Emulator-Test (bumble): sendet LE und ist klassisch sichtbar."""
import asyncio, sys
from bumble.core import AdvertisingData
from bumble.device import Device, DeviceConfiguration
from bumble.hci import Address
from bumble.transport import open_transport

async def main():
    async with await open_transport(sys.argv[1] if len(sys.argv) > 1 else 'android-netsim') as t:
        ad = bytes(AdvertisingData([(AdvertisingData.FLAGS, bytes([6])), (AdvertisingData.COMPLETE_LOCAL_NAME, b'BZTEST-LE'), (AdvertisingData.INCOMPLETE_LIST_OF_16_BIT_SERVICE_CLASS_UUIDS, bytes([0x0f, 0x18]))]))
        cfg = DeviceConfiguration(name='BZTEST-BOX', address=Address('C4:11:22:33:44:55'), class_of_device=0x240414, classic_enabled=True, le_enabled=True, advertising_data=ad, advertising_interval_min=100, advertising_interval_max=100)
        d = Device.from_config_with_hci(cfg, t.source, t.sink)
        await d.power_on(); await d.start_advertising(auto_restart=True); await d.set_discoverable(True); await d.set_connectable(True)
        print('sendet', d.random_address, d.public_address, flush=True); await asyncio.sleep(900)
asyncio.run(main())
