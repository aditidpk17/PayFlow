package com.project.payflow.customer;

import com.project.payflow.common.exception.CustomerAlreadyExistsException;
import com.project.payflow.common.exception.GlobalExceptionHandler;
import com.project.payflow.customer.dto.CustomerRegistrationRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/customers")
public class CustomerController {
    private final CustomerService customerService;
    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }
    @PostMapping("/register")
    public ResponseEntity<Void> registerCustomer(@Valid  @RequestBody CustomerRegistrationRequest customerRegistrationRequest) {
        customerService.registerCustomer(customerRegistrationRequest.name(), customerRegistrationRequest.email());
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }
}
