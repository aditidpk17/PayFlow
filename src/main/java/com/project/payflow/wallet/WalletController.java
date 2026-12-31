package com.project.payflow.wallet;

import com.project.payflow.transaction.dto.TransactionHistoryResponse;
import com.project.payflow.wallet.dto.WalletDepositRequest;
import com.project.payflow.wallet.dto.WalletTransferRequest;
import com.project.payflow.wallet.dto.WalletWithdrawalRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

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

    @PostMapping("/transfer")
    public ResponseEntity<Void> transferBetweenWallets(@Valid @RequestBody WalletTransferRequest walletTransferRequest) {
        walletService.transfer(walletTransferRequest.fromCustomerId(), walletTransferRequest.toCustomerId(), walletTransferRequest.amount());
        return ResponseEntity.status(HttpStatus.OK).build();
    }

    @GetMapping("/{customerId}/transactions")
    public ResponseEntity<List<TransactionHistoryResponse>> transactionHistory(@PathVariable Long customerId) {
        List<TransactionHistoryResponse> transactionHistoryResponse = walletService.getTransactionHistory(customerId);
        return ResponseEntity.status(HttpStatus.OK).body(transactionHistoryResponse);
    }
}
