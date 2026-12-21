package ru.bmstu.rip.carrental.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "cars")
public class Car {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 60)
    private String brand;

    @Column(nullable = false, length = 80)
    private String model;

    @Column(name = "production_year", nullable = false)
    private int year;

    @Column(nullable = false, length = 15)
    private String registrationNumber;

    @Column(nullable = false, length = 40)
    private String carClass;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal dailyRate;

    @Column(nullable = false)
    private boolean archived;

    protected Car() {
    }

    public Car(String brand, String model, int year, String registrationNumber, String carClass, BigDecimal dailyRate) {
        update(brand, model, year, registrationNumber, carClass, dailyRate);
    }

    public void update(String brand, String model, int year, String registrationNumber, String carClass, BigDecimal dailyRate) {
        this.brand = brand;
        this.model = model;
        this.year = year;
        this.registrationNumber = registrationNumber;
        this.carClass = carClass;
        this.dailyRate = dailyRate;
    }

    public void archive() {
        archived = true;
    }

    public Long getId() {
        return id;
    }

    public String getBrand() {
        return brand;
    }

    public String getModel() {
        return model;
    }

    public int getYear() {
        return year;
    }

    public String getRegistrationNumber() {
        return registrationNumber;
    }

    public String getCarClass() {
        return carClass;
    }

    public BigDecimal getDailyRate() {
        return dailyRate;
    }
}
