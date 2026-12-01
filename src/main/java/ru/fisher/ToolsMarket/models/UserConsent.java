package ru.fisher.ToolsMarket.models;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Факт предоставления согласия на обработку персональных данных.
 * Хранится отдельно от пользователя, чтобы фиксировать цель, версию документа
 * и дату согласия.
 */
@Entity
@Table(name = "user_consent")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserConsent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 64)
    private String purpose;

    @Column(name = "document_code", nullable = false, length = 64)
    private String documentCode;

    @Column(name = "document_version", nullable = false, length = 20)
    private String documentVersion;

    @Column(name = "document_date", nullable = false)
    private LocalDate documentDate;

    @Column(name = "granted_at", nullable = false)
    @Builder.Default
    private Instant grantedAt = Instant.now();

    @Column(name = "ip_address", length = 64)
    private String ipAddress;

    @Column(name = "user_agent", length = 512)
    private String userAgent;

    @Column(name = "revoked_at")
    private Instant revokedAt;
}
