CREATE TABLE IF NOT EXISTS portfolio_meta (
    id INT PRIMARY KEY, initialized BOOLEAN NOT NULL
) ENGINE=InnoDB;
INSERT IGNORE INTO portfolio_meta(id, initialized) VALUES(1, FALSE);
CREATE TABLE IF NOT EXISTS products (
    id INT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL, price_paise BIGINT NOT NULL, stock INT NOT NULL,
    category VARCHAR(80) NOT NULL DEFAULT 'General',
    supplier VARCHAR(100) NOT NULL DEFAULT 'Unassigned',
    reorder_point INT NOT NULL DEFAULT 5,
    CHECK (price_paise > 0), CHECK (stock >= 0), CHECK (reorder_point >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS orders (
    id INT PRIMARY KEY AUTO_INCREMENT,
    total_paise BIGINT NOT NULL, status VARCHAR(16) NOT NULL, created VARCHAR(35) NOT NULL,
    CHECK (status IN ('PLACED','FULFILLED','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS order_lines (
    order_id INT NOT NULL, line_no INT NOT NULL, product_id INT NOT NULL,
    name VARCHAR(100) NOT NULL, qty INT NOT NULL, price_paise BIGINT NOT NULL,
    PRIMARY KEY (order_id,line_no),
    FOREIGN KEY(order_id) REFERENCES orders(id),
    FOREIGN KEY(product_id) REFERENCES products(id), CHECK (qty > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS stock_movements (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    product_id INT NOT NULL, product_name VARCHAR(100) NOT NULL,
    reason VARCHAR(32) NOT NULL, delta INT NOT NULL, stock_after INT NOT NULL,
    created VARCHAR(35) NOT NULL,
    FOREIGN KEY(product_id) REFERENCES products(id), CHECK(stock_after >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
