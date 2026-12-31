package com.project.payflow.wallet;

import com.project.payflow.common.exception.CustomerNotFoundException;
import com.project.payflow.common.exception.SameWalletTransferException;
import com.project.payflow.transaction.TransactionRepository;
import com.project.payflow.transaction.Transactions;
import com.project.payflow.transaction.dto.TransactionHistoryResponse;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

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

    @Transactional
    public void transfer(Long senderId, Long receiverId, BigDecimal amount) {
        if (senderId.equals(receiverId)) {
            throw new SameWalletTransferException("Sender and receiver wallets cannot be the same.");
        }

        // Both A → B and B → A lock the lower customer ID first.
        // The request still determines which wallet sends the money.
        Wallet senderWallet;
        Wallet receiverWallet;
        if (senderId < receiverId) {
            senderWallet = walletRepository.findWalletByCustomerId(senderId);
            receiverWallet = walletRepository.findWalletByCustomerId(receiverId);
        } else {
            receiverWallet = walletRepository.findWalletByCustomerId(receiverId);
            senderWallet = walletRepository.findWalletByCustomerId(senderId);
        }

        if (senderWallet == null) {
            throw new CustomerNotFoundException("Sender wallet not found for customer with ID: " + senderId);
        }
        if (receiverWallet == null) {
            throw new CustomerNotFoundException("Receiver wallet not found for customer with ID: " + receiverId);
        }

        senderWallet.debit(amount);
        receiverWallet.credit(amount);

        Transactions transaction = new Transactions(
                amount, senderWallet.getId(), receiverWallet.getId(), "TRANSFER", "COMPLETED"
        );
        transactionRepository.save(transaction);
    }

    @Transactional
    public List<TransactionHistoryResponse> getTransactionHistory(Long customerId) {
        Wallet wallet = walletRepository.findByCustomerId(customerId);
        if(wallet == null) {
            throw new CustomerNotFoundException("Wallet not found for customer with ID: " + customerId);
        }
        List<Transactions> transactions = transactionRepository.findBySourceWalletIdOrDestinationWalletId(wallet.getId());
        return transactions.stream()
                .map(transaction -> new TransactionHistoryResponse(
                        transaction.getId(),
                        transaction.getTransactionType(),
                        transaction.getAmount(),
                        transaction.getStatus(),
                        transaction.getCreatedAt()
                ))
                .toList();
    }
}
