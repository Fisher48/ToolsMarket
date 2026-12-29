package ru.fisher.ToolsMarket.models;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "product_availability_alias")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductAvailabilityAlias {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Enumerated(EnumType.STRING)
    @Column(name = "alias_type", nullable = false, length = 16)
    private AvailabilityAliasType aliasType;

    @Column(name = "raw_value", nullable = false, length = 1024)
    private String rawValue;

    @Column(name = "normalized_value", nullable = false, length = 512)
    private String normalizedValue;

    @Column(nullable = false, length = 32)
    @Builder.Default
    private String source = "AVAILABILITY_IMPORT";

    @Column(name = "auto_matched", nullable = false)
    @Builder.Default
    private boolean autoMatched = false;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "last_seen_at", nullable = false)
    @Builder.Default
    private Instant lastSeenAt = Instant.now();
}
