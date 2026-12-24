package com.ordermesh.store;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "products")
public class Product extends PanacheEntityBase {
    @Id public String id;
    public String name;
    public String category;
    public BigDecimal price;
    public int stock;
}
