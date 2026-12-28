package com.autoapply.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CryptoServiceTest {

    private final CryptoService cryptoService = new CryptoService("test-secret-key-32-chars-minimum!!");

    @Test
    void encryptAndDecryptRoundTrip() {
        String plain = "super-secret-api-key-12345";
        String encrypted = cryptoService.encrypt(plain);

        assertNotNull(encrypted);
        assertTrue(encrypted.startsWith("enc:v1:"));
        assertNotEquals(plain, encrypted);
        assertEquals(plain, cryptoService.decrypt(encrypted));
    }

    @Test
    void encryptionUsesRandomIvEachTime() {
        String first = cryptoService.encrypt("same-password");
        String second = cryptoService.encrypt("same-password");

        assertNotEquals(first, second);
        assertEquals("same-password", cryptoService.decrypt(first));
        assertEquals("same-password", cryptoService.decrypt(second));
    }

    @Test
    void handlesBlankAndMasksCleanly() {
        assertEquals("", cryptoService.encrypt(""));
        assertEquals("", cryptoService.decrypt(""));
        assertEquals("****5678", cryptoService.mask("12345678"));
        assertEquals("****", cryptoService.mask("abc"));
    }
}
