#!/usr/bin/env python3
"""Encrypt only the NEW com.latchi.winpc development signer for authorized private recovery.
Never reads prior application keys, global credentials, environment dumps or production signing.
"""
from pathlib import Path
import base64,hashlib,json,os,sys
from cryptography.hazmat.primitives import serialization,hashes
from cryptography.hazmat.primitives.asymmetric import padding
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
ROOT=Path(__file__).resolve().parents[1]
key=Path(sys.argv[1]);dest=Path(sys.argv[2]);assert key.name=='winpc-test.keystore'and key.parent.name=='.private-ci'
assert key.is_file()and key.stat().st_size<32768
expected=json.loads((ROOT/'ci/test-signer-certificate.json').read_text());assert expected['applicationId']=='com.latchi.winpc.next'
private,certificate,_=pkcs12.load_key_and_certificates(key.read_bytes(),b'android')
assert certificate and private and hashlib.sha256(certificate.public_bytes(serialization.Encoding.DER)).hexdigest()==expected['certificate_sha256'],'PRESERVED_TEST_SIGNER_CERTIFICATE_MISMATCH'
assert private.public_key().public_numbers()==certificate.public_key().public_numbers(),'TEST_KEY_CERTIFICATE_MISMATCH'
public=json.loads((ROOT/'ci/test-signer-recovery-public.json').read_text());der=base64.b64decode(public['public_der_base64']);assert hashlib.sha256(der).hexdigest()==public['sha256']
pub=serialization.load_der_public_key(der);aes=AESGCM.generate_key(bit_length=256);nonce=os.urandom(12);aad=b'com.latchi.winpc.next:test-signer:v1'
envelope={'schema':1,'applicationId':'com.latchi.winpc.next','scope':'NEW_APP_DEBUG_TEST_ONLY_NOT_PRODUCTION','recovery_public_sha256':public['sha256'],'encrypted_key':base64.b64encode(pub.encrypt(aes,padding.OAEP(mgf=padding.MGF1(hashes.SHA256()),algorithm=hashes.SHA256(),label=None))).decode(),'nonce':base64.b64encode(nonce).decode(),'ciphertext':base64.b64encode(AESGCM(aes).encrypt(nonce,key.read_bytes(),aad)).decode()}
dest.parent.mkdir(parents=True,exist_ok=True);dest.write_text(json.dumps(envelope,indent=2)+'\n');print('NEW_TEST_SIGNER_ENCRYPTED_NO_PLAINTEXT_KEY_ARTIFACT')
