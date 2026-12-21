package ru.bmstu.rip.carrental.dto.response;

import ru.bmstu.rip.carrental.entity.Customer;

public record CustomerResponse(long id, String name, String email) {
    public static CustomerResponse from(Customer customer) {
        return new CustomerResponse(customer.getId(), customer.getName(), customer.getEmail());
    }
}
