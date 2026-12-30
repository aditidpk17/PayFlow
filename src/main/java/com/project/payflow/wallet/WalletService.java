package com.project.payflow.wallet;

import com.project.payflow.common.exception.CustomerNotFoundException;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class WalletService {
    @Autowired
    private WalletRepository walletRepository;

//    @Transactional
    public void deposit(Long customerId, BigDecimal amount) {
        Wallet wallet = walletRepository.findWalletByCustomerId(customerId);
        if(wallet == null) {
            throw new CustomerNotFoundException("Wallet not found for customer with ID: " + customerId);
        }
        wallet.credit(amount);
    }
}
