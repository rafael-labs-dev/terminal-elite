import importlib.util
import unittest
from pathlib import Path
spec=importlib.util.spec_from_file_location("guard",Path(__file__).resolve().parents[1]/"scripts/verificar-identidade-produto.py")
guard=importlib.util.module_from_spec(spec)
spec.loader.exec_module(guard)
BAD="package: name='com.terminal.elite' versionCode='1034' versionName='1.0'\nnative-code: 'arm64-v8a'\n"
XML='    A: http://schemas.android.com/apk/res/android:sharedUserId(0x0101000b)="com.terminal.elite" (Raw: "com.terminal.elite")'
SIG='Verifies\nVerified using v2 scheme (APK Signature Scheme v2): true\nVerified using v3 scheme (APK Signature Scheme v3): true\nNumber of signers: 1\nSigner #1 certificate SHA-256 digest: '+guard.CERT+'\n'
class TestGuard(unittest.TestCase):
    def test_product(self): self.assertEqual(guard.check_identity(BAD,XML),1034)
    def test_baseline(self): self.assertEqual(guard.check_identity(BAD.replace('1034','1033'),XML,True),1033)
    def test_reject_old(self):
        with self.assertRaises(ValueError): guard.check_identity(BAD.replace('1034','1033'),XML)
    def test_wrong_package(self):
        with self.assertRaises(ValueError): guard.check_identity(BAD.replace('com.terminal.elite','com.termux'),XML)
    def test_uid(self):
        for x in ('',XML.replace('com.terminal.elite','com.termux'),XML+'\n A: android:sharedUserMaxSdkVersion(0x123)=32'):
            with self.assertRaises(ValueError): guard.check_identity(BAD,x)
    def test_abi(self):
        with self.assertRaises(ValueError): guard.check_identity(BAD.replace('arm64-v8a','x86_64'),XML)
    def test_signature(self): guard.check_signature(SIG)
    def test_wrong_cert(self):
        with self.assertRaises(ValueError): guard.check_signature(SIG.replace(guard.CERT,'0'*64))
    def test_multi_signer(self):
        with self.assertRaises(ValueError): guard.check_signature(SIG.replace('Number of signers: 1','Number of signers: 2'))
    def test_v3_missing(self):
        with self.assertRaises(ValueError): guard.check_signature(SIG.replace('v3): true','v3): false'))
if __name__=="__main__": unittest.main()
