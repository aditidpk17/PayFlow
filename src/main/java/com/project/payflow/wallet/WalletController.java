package com.project.payflow.wallet;

import com.project.payflow.wallet.dto.WalletDepositRequest;
import com.project.payflow.wallet.dto.WalletWithdrawalRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/wallets")
public class WalletController {
    private final WalletService walletService;
    public WalletController(WalletService walletService){
        this.walletService = walletService;
    }

    @PostMapping("/deposit")
    public ResponseEntity<Void> depositToWallet(@Valid @RequestBody WalletDepositRequest walletDepositRequest) {
        walletService.deposit(walletDepositRequest.customerId(), walletDepositRequest.amount());
        return ResponseEntity.status(HttpStatus.OK).build();
    }

    @PostMapping("/withdraw")
    public ResponseEntity<Void> withdrawFromWallet(@Valid @RequestBody WalletWithdrawalRequest walletWithdrawalRequest) {
        walletService.withdraw(walletWithdrawalRequest.customerId(), walletWithdrawalRequest.amount());
        return ResponseEntity.status(HttpStatus.OK).build();
    }
}
