package com.project.payflow.transaction;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TransactionRepository extends JpaRepository<Transactions, Long> {
    @Query("""
    SELECT t FROM Transactions t
    WHERE t.sourceWalletId = :walletId
       OR t.destinationWalletId = :walletId
    ORDER BY t.createdAt DESC, t.id DESC
    """)
    List<Transactions> findBySourceWalletIdOrDestinationWalletId(Long walletId);
}
