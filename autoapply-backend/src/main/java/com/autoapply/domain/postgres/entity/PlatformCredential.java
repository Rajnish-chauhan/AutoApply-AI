package com.autoapply.domain.postgres.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "platform_credentials", indexes = {
        @Index(name = "idx_cred_key", columnList = "credentialKey", unique = true)
})
public class PlatformCredential {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String credentialKey; // e.g. "indeed", "naukri", "linkedin", "smtp", "cloud_ai"

    @Column(length = 255)
    private String username;

    @Column(length = 1024)
    private String encryptedSecret; // AES-256-GCM encrypted password or API key

    @Column(length = 255)
    private String host;

    private Integer port;

    private Boolean verified = false;

    private Instant updatedAt = Instant.now();

    @PrePersist
    @PreUpdate
    public void touch() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getCredentialKey() {
        return credentialKey;
    }

    public void setCredentialKey(String credentialKey) {
        this.credentialKey = credentialKey;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getEncryptedSecret() {
        return encryptedSecret;
    }

    public void setEncryptedSecret(String encryptedSecret) {
        this.encryptedSecret = encryptedSecret;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public Integer getPort() {
        return port;
    }

    public void setPort(Integer port) {
        this.port = port;
    }

    public boolean isVerified() {
        return Boolean.TRUE.equals(verified);
    }

    public void setVerified(Boolean verified) {
        this.verified = Boolean.TRUE.equals(verified);
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
