package ru.fisher.ToolsMarket.supplierimport.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.supplierimport.model.ImportJob;
import ru.fisher.ToolsMarket.supplierimport.model.ImportJobStatus;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Состояние задания меняется точечными UPDATE, а не save() целой сущности: воркер и контроллер
 * (пауза, продолжение) работают одновременно, и перезапись всей строки теряла бы чужие изменения.
 */
public interface ImportJobRepository extends JpaRepository<ImportJob, Long> {

    List<ImportJob> findTop20ByOrderByIdDesc();

    @Query("SELECT j.status FROM ImportJob j WHERE j.id = :id")
    ImportJobStatus statusOf(@Param("id") Long id);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ImportJob j SET j.processed = j.processed + :delta WHERE j.id = :id")
    void addProcessed(@Param("id") Long id, @Param("delta") int delta);

    /** Переводит задание в {@code to}, только если сейчас оно в одном из статусов {@code from}. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ImportJob j SET j.status = :to, j.error = :error, j.finishedAt = :finishedAt "
            + "WHERE j.id = :id AND j.status IN :from")
    int transition(@Param("id") Long id,
                   @Param("from") Collection<ImportJobStatus> from,
                   @Param("to") ImportJobStatus to,
                   @Param("error") String error,
                   @Param("finishedAt") Instant finishedAt);

    /** Для восстановления после рестарта: переводит все задания из {@code from} в {@code to}. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ImportJob j SET j.status = :to WHERE j.status = :from")
    int transitionAll(@Param("from") ImportJobStatus from, @Param("to") ImportJobStatus to);
}
