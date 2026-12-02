package ru.fisher.ToolsMarket.supplierimport.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.supplierimport.model.ImportDecision;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItem;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;

import java.util.Collection;
import java.util.List;

public interface ImportItemRepository extends JpaRepository<ImportItem, Long>, JpaSpecificationExecutor<ImportItem> {

    /** Очередная порция необработанных позиций; Pageable задаёт размер порции. */
    List<ImportItem> findByJobIdAndStatusOrderByRowNumAsc(Long jobId, ImportItemStatus status, Pageable pageable);

    List<ImportItem> findByJobIdAndStatusAndAppliedAtIsNullOrderByRowNumAsc(Long jobId, ImportItemStatus status);

    /**
     * Позиции для «Применить»: найденные и ранее упавшие именно при применении. Поисковые ошибки
     * (нет карточки, 403, занятый артикул) сюда не попадают — их возвращает «Повторить ошибки».
     */
    @Query("SELECT i FROM ImportItem i WHERE i.jobId = :jobId AND i.appliedAt IS NULL "
            + "AND (i.status = :found OR (i.status = :error AND i.message LIKE :applyErrorPrefix)) "
            + "ORDER BY i.rowNum ASC")
    List<ImportItem> findForApply(@Param("jobId") Long jobId,
                                  @Param("found") ImportItemStatus found,
                                  @Param("error") ImportItemStatus error,
                                  @Param("applyErrorPrefix") String applyErrorPrefix);

    List<ImportItem> findByJobIdAndDecisionOrderByRowNumAsc(Long jobId, ImportDecision decision);

    List<ImportItem> findByJobIdAndStatusOrderByRowNumAsc(Long jobId, ImportItemStatus status);

    long countByJobIdAndAppliedAtIsNotNull(Long jobId);

    long countByJobIdAndStatus(Long jobId, ImportItemStatus status);

    @Query("SELECT i.status, COUNT(i) FROM ImportItem i WHERE i.jobId = :jobId GROUP BY i.status")
    List<Object[]> countByStatus(@Param("jobId") Long jobId);

    @Query("SELECT i.decision, COUNT(i) FROM ImportItem i WHERE i.jobId = :jobId AND i.decision IS NOT NULL GROUP BY i.decision")
    List<Object[]> countByDecision(@Param("jobId") Long jobId);

    /** Причины по статусу, от частых к редким: показывает, почему позиции не найдены. */
    @Query("SELECT i.message, COUNT(i) FROM ImportItem i WHERE i.jobId = :jobId AND i.status = :status "
            + "GROUP BY i.message ORDER BY COUNT(i) DESC")
    List<Object[]> countByMessage(@Param("jobId") Long jobId, @Param("status") ImportItemStatus status);

    @Query("SELECT i FROM ImportItem i WHERE i.jobId = :jobId AND i.categoryProposal IS NOT NULL AND i.appliedAt IS NULL")
    List<ImportItem> findWithProposal(@Param("jobId") Long jobId);

    /** Утверждает все найденные позиции с указанными решениями, у которых уже есть цена. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ImportItem i SET i.approved = true WHERE i.jobId = :jobId AND i.status = :found "
            + "AND i.decision IN :decisions AND i.finalPrice IS NOT NULL "
            + "AND i.rejected = false AND i.approved = false AND i.appliedAt IS NULL")
    int approveAll(@Param("jobId") Long jobId,
                   @Param("found") ImportItemStatus found,
                   @Param("decisions") Collection<ImportDecision> decisions);

    /** Возвращает позиции с ошибкой в очередь обработки; уже применённые не трогает. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ImportItem i SET i.status = :pending, i.message = NULL, i.approved = false, i.rejected = false "
            + "WHERE i.jobId = :jobId AND i.status = :error AND i.appliedAt IS NULL")
    int resetErrors(@Param("jobId") Long jobId,
                    @Param("pending") ImportItemStatus pending,
                    @Param("error") ImportItemStatus error);
}
