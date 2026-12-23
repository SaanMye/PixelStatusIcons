from datetime import datetime, timedelta, timezone
from hashlib import sha256
from pathlib import Path
from struct import pack, unpack_from, pack_into

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa
from cryptography.x509.oid import NameOID

MAGIC=b'APK Sig Block 42'
V2_ID=0x7109871a
ALGORITHM=0x0103
CHUNK_SIZE=1024*1024

def lp(v):
    return pack('<I',len(v))+v

def directory(apk):
    end=apk.rindex(b'PK\x05\x06')
    assert end+22+unpack_from('<H',apk,end+20)[0]==len(apk)
    directory=unpack_from('<I',apk,end+16)[0]
    assert apk[directory:directory+4]==b'PK\x01\x02'
    return end,directory

def digest(segments):
    hashes=[]
    for data in segments:
        for start in range(0,len(data),CHUNK_SIZE):
            chunk=data[start:start+CHUNK_SIZE]
            hashes.append(sha256(b'\xa5'+lp(chunk)).digest())
    return sha256(b'\x5a'+pack('<I',len(hashes))+b''.join(hashes)).digest()

def initialize_key(path, common_name='Pixel Status Icons Lab Beta'):
    path.mkdir(mode=0o700,exist_ok=True)
    if (path/'private.pem').is_file():
        key=serialization.load_pem_private_key((path/'private.pem').read_bytes(),None)
        cert=(path/'certificate.der').read_bytes()
        if x509.load_der_x509_certificate(cert).public_key().public_numbers() != key.public_key().public_numbers():
            raise ValueError('Signing key and certificate differ')
        return key,cert
    key=rsa.generate_private_key(public_exponent=65537,key_size=3072)
    subject=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,common_name)])
    today=datetime.now(timezone.utc)
    cert=(x509.CertificateBuilder().subject_name(subject).issuer_name(subject)
          .public_key(key.public_key()).serial_number(x509.random_serial_number())
          .not_valid_before(today-timedelta(days=1)).not_valid_after(today+timedelta(days=7300))
          .sign(key,hashes.SHA256()).public_bytes(serialization.Encoding.DER))
    with key_file(path/'private.pem') as output:
        output.write(key.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
    (path/'certificate.der').write_bytes(cert)
    return key,cert

def key_file(path):
    import os
    return os.fdopen(os.open(path,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600),'wb')

def sign(unsigned,key,certificate):
    end,start=directory(unsigned)
    block_digest=digest((unsigned[:start],unsigned[start:end],unsigned[end:]))
    public=key.public_key().public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo)
    data=lp(lp(pack('<I',ALGORITHM)+lp(block_digest)))+lp(lp(certificate))+lp(b'')
    signature=key.sign(data,padding.PKCS1v15(),hashes.SHA256())
    v2=lp(lp(data)+lp(lp(pack('<I',ALGORITHM)+lp(signature)))+lp(public))
    value=lp(v2)
    entry=pack('<QI',4+len(value),V2_ID)+value
    size=8+len(entry)+len(MAGIC)
    block=pack('<Q',size)+entry+pack('<Q',size)+MAGIC
    trailer=bytearray(unsigned[end:])
    pack_into('<I',trailer,16,start+len(block))
    return unsigned[:start]+block+unsigned[start:end]+trailer

def unlp(data,offset=0):
    size=unpack_from('<I',data,offset)[0]
    return data[offset+4:offset+4+size],offset+4+size

def verify(apk):
    end,central=directory(apk)
    assert apk[central-16:central]==MAGIC
    size=unpack_from('<Q',apk,central-24)[0]
    start=central-8-size
    assert unpack_from('<Q',apk,start)[0]==size
    pair,ident=unpack_from('<QI',apk,start+8)
    assert ident==V2_ID and pair+8==size-24
    values,_=unlp(apk,start+20)
    signer,_=unlp(values)
    data,k=unlp(signer)
    signatures,k=unlp(signer,k)
    public,_=unlp(signer,k)
    sig,_=unlp(signatures)
    assert unpack_from('<I',sig)[0]==ALGORITHM
    signature,_=unlp(sig,4)
    pub=serialization.load_der_public_key(public)
    pub.verify(signature,data,padding.PKCS1v15(),hashes.SHA256())
    digests,k=unlp(data)
    certs,k=unlp(data,k)
    cert,_=unlp(certs)
    assert x509.load_der_x509_certificate(cert).public_key().public_numbers()==pub.public_numbers()
    record,_=unlp(digests)
    assert unpack_from('<I',record)[0]==ALGORITHM
    expected,_=unlp(record,4)
    old_trailer=bytearray(apk[end:])
    pack_into('<I',old_trailer,16,start)
    assert expected==digest((apk[:start],apk[central:end],old_trailer))
    return sha256(cert).hexdigest()
