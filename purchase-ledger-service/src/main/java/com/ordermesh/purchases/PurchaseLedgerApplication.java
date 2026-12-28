package com.ordermesh.purchases;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class PurchaseLedgerApplication {
    public static void main(String[] args) { SpringApplication.run(PurchaseLedgerApplication.class, args); }
}
