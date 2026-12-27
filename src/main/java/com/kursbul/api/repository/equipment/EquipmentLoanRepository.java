package com.kursbul.api.repository.equipment;

import com.kursbul.api.entity.equipment.EquipmentLoanEntity;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link EquipmentLoanEntity}. A loan is always looked up together with its item and the provider of the path. */
public interface EquipmentLoanRepository extends JpaRepository<EquipmentLoanEntity, UUID>, JpaSpecificationExecutor<EquipmentLoanEntity> {

    @Override
    @EntityGraph(attributePaths = {"student", "item", "recordedBy", "returnedBy"})
    Page<EquipmentLoanEntity> findAll(Specification<EquipmentLoanEntity> spec, Pageable pageable);


    @EntityGraph(attributePaths = {"item", "student", "recordedBy", "returnedBy"})
    @Query("select l from EquipmentLoanEntity l where l.id = :id and l.item.id = :itemId and l.item.provider.id = :providerId")
    Optional<EquipmentLoanEntity> findOfItem(@Param("id") UUID id, @Param("itemId") UUID itemId, @Param("providerId") UUID providerId);

    /** The pieces of an item that are out on returnable loans. */
    @Query("select coalesce(sum(l.quantity - l.returnedQuantity), 0) from EquipmentLoanEntity l "
            + "where l.item.id = :itemId and l.returnable = true and l.returnedQuantity < l.quantity")
    long outOf(@Param("itemId") UUID itemId);

    /** Rows of (item id, out) for some items. */
    @Query("select l.item.id, sum(l.quantity - l.returnedQuantity) from EquipmentLoanEntity l "
            + "where l.item.id in :itemIds and l.returnable = true and l.returnedQuantity < l.quantity group by l.item.id")
    List<Object[]> outOfItems(@Param("itemIds") Collection<UUID> itemIds);

    boolean existsByItem_Id(UUID itemId);

    long countByItem_Id(UUID itemId);

    /** Loans of an item, newest first, for the history (a page window: the caller merges with the adjustments). */
    @EntityGraph(attributePaths = {"student", "recordedBy", "returnedBy"})
    List<EquipmentLoanEntity> findByItem_IdOrderByCreatedAtDescIdDesc(UUID itemId, Pageable pageable);

    /** status: ALL, OPEN (returnable and not fully back) or CLOSED (everything else). */
    @EntityGraph(attributePaths = {"student", "item"})
    @Query(value = "select l from EquipmentLoanEntity l where l.item.id = :itemId and (:status = 'ALL' "
            + "or (:status = 'OPEN' and l.returnable = true and l.returnedQuantity < l.quantity) "
            + "or (:status = 'CLOSED' and not (l.returnable = true and l.returnedQuantity < l.quantity))) order by l.givenOn desc, l.createdAt desc, l.id desc",
            countQuery = "select count(l) from EquipmentLoanEntity l where l.item.id = :itemId and (:status = 'ALL' "
                    + "or (:status = 'OPEN' and l.returnable = true and l.returnedQuantity < l.quantity) "
                    + "or (:status = 'CLOSED' and not (l.returnable = true and l.returnedQuantity < l.quantity)))")
    Page<EquipmentLoanEntity> findOfItemByStatus(@Param("itemId") UUID itemId, @Param("status") String status, Pageable pageable);

    @EntityGraph(attributePaths = {"student", "item"})
    @Query(value = "select l from EquipmentLoanEntity l where l.student.id = :studentId and l.item.provider.id = :providerId and (:status = 'ALL' "
            + "or (:status = 'OPEN' and l.returnable = true and l.returnedQuantity < l.quantity) "
            + "or (:status = 'CLOSED' and not (l.returnable = true and l.returnedQuantity < l.quantity))) order by l.givenOn desc, l.createdAt desc, l.id desc",
            countQuery = "select count(l) from EquipmentLoanEntity l where l.student.id = :studentId and l.item.provider.id = :providerId and (:status = 'ALL' "
                    + "or (:status = 'OPEN' and l.returnable = true and l.returnedQuantity < l.quantity) "
                    + "or (:status = 'CLOSED' and not (l.returnable = true and l.returnedQuantity < l.quantity)))")
    Page<EquipmentLoanEntity> findOfStudentByStatus(@Param("studentId") UUID studentId, @Param("providerId") UUID providerId,
                                                    @Param("status") String status, Pageable pageable);

    /** Open returnable loans whose expected return day is before {@code today}, the oldest first. */
    @EntityGraph(attributePaths = {"student", "item"})
    @Query(value = "select l from EquipmentLoanEntity l where l.item.provider.id = :providerId and l.returnable = true and l.returnedQuantity < l.quantity "
            + "and l.expectedBackOn is not null and l.expectedBackOn < :today order by l.expectedBackOn, l.id",
            countQuery = "select count(l) from EquipmentLoanEntity l where l.item.provider.id = :providerId and l.returnable = true "
                    + "and l.returnedQuantity < l.quantity and l.expectedBackOn is not null and l.expectedBackOn < :today")
    Page<EquipmentLoanEntity> findOverdue(@Param("providerId") UUID providerId, @Param("today") LocalDate today, Pageable pageable);

    /** Everything that is out (the "who holds what" sheet), by item then student. */
    @EntityGraph(attributePaths = {"student", "item"})
    @Query("select l from EquipmentLoanEntity l where l.item.provider.id = :providerId and l.returnable = true and l.returnedQuantity < l.quantity "
            + "order by l.item.nameKey, l.givenOn, l.id")
    List<EquipmentLoanEntity> findAllOpenOfProvider(@Param("providerId") UUID providerId, Pageable pageable);

    @Query("select count(l) from EquipmentLoanEntity l where l.item.provider.id = :providerId and l.returnable = true and l.returnedQuantity < l.quantity")
    long countOpenOfProvider(@Param("providerId") UUID providerId);

    /** Open returnable loans of a student (a student with equipment out cannot be deleted). */
    @Query("select count(l) from EquipmentLoanEntity l where l.student.id = :studentId and l.returnable = true and l.returnedQuantity < l.quantity")
    long countOpenOfStudent(@Param("studentId") UUID studentId);

    long countByStudent_Id(UUID studentId);

    /** The pieces a student holds now on returnable loans of this provider. */
    @Query("select coalesce(sum(l.quantity - l.returnedQuantity), 0) from EquipmentLoanEntity l where l.student.id = :studentId "
            + "and l.item.provider.id = :providerId and l.returnable = true and l.returnedQuantity < l.quantity")
    long heldBy(@Param("studentId") UUID studentId, @Param("providerId") UUID providerId);
}
