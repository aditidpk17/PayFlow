package com.project.payflow.customer;

import com.project.payflow.common.exception.CustomerAlreadyExistsException;
import com.project.payflow.wallet.Wallet;
import com.project.payflow.wallet.WalletRepository;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class CustomerService {
    @Autowired
    private CustomerRepository customerRepository;
    @Autowired
    private WalletRepository walletRepository;

    @Transactional
    public Customer registerCustomer(String name, String email) {
        Customer customer = new Customer(name, email);
        if(customerRepository.findCustomerByEmail(email) != null) {
            throw new CustomerAlreadyExistsException("Customer with email " + email + " already exists.");
        }
        customerRepository.save(customer);
        Wallet wallet = new Wallet(customer);
        walletRepository.save(wallet);
        return customer;
    }
}
