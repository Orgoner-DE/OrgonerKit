import struct,sys
f=open(sys.argv[1],'rb'); f.seek(1024*1024); bs=f.read(512)
res=struct.unpack_from('<H',bs,14)[0]
f.seek(1024*1024+res*512+4); fat1=struct.unpack('<I',f.read(4))[0]
print('FAT sauber' if fat1 & 0x08000000 else 'FAT DIRTY (nicht sauber ausgehaengt)')
