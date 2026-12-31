package com.project.payflow.wallet;

import com.project.payflow.common.exception.CustomerNotFoundException;
import com.project.payflow.transaction.TransactionRepository;
import com.project.payflow.transaction.Transactions;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class WalletService {
    @Autowired
    private WalletRepository walletRepository;
    @Autowired
    private TransactionRepository transactionRepository;
    @Transactional
    public void deposit(Long customerId, BigDecimal amount) {
        Wallet wallet = walletRepository.findWalletByCustomerId(customerId);
        if(wallet == null) {
            throw new CustomerNotFoundException("Wallet not found for customer with ID: " + customerId);
        }
        wallet.credit(amount);
        Transactions transaction = new Transactions(
                amount, null, wallet.getId(), "DEPOSIT", "COMPLETED"
        );
        transactionRepository.save(transaction);
    }

    @Transactional
    public void withdraw(Long customerId, BigDecimal amount) {
        Wallet wallet = walletRepository.findWalletByCustomerId(customerId);
        if(wallet == null) {
            throw new CustomerNotFoundException("Wallet not found for customer with ID: " + customerId);
        }
        wallet.debit(amount);
        Transactions transaction = new Transactions(
                amount, wallet.getId(), null, "WITHDRAWAL", "COMPLETED"
        );
        transactionRepository.save(transaction);
    }
}
