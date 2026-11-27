package com.shop.service;

import com.shop.exceptions.OrderProcessingException;
import com.shop.exceptions.OutOfStockException;
import com.shop.exceptions.ProductNotFoundException;
import com.shop.model.Invoice;
import com.shop.model.Order;
import com.shop.model.Product;
import com.shop.repository.OrderRepository;
import com.shop.repository.ProductRepository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Processes orders: checks stock, creates the invoice, saves the order and decreases stock.
 */
public class OrderProcessor {

    private static final int THREADS_COUNT = 10;

    private final ProductRepository productRepository;
    private final InvoiceGenerator invoiceGenerator;
    private final OrderRepository orderRepository;
    private final Object stockLock = new Object();

    public OrderProcessor(ProductRepository repository, InvoiceGenerator invoice, OrderRepository orderRepository) {
        this.productRepository = Objects.requireNonNull(repository, "Repository cannot be null");
        this.invoiceGenerator = Objects.requireNonNull(invoice, "Invoice Generator cannot be null");
        this.orderRepository = Objects.requireNonNull(orderRepository, "Order Repository cannot be null");
    }

    /**
     * Processes orders one by one in the calling thread.
     *
     * @return one result per order, in the same order as {@code orders};
     *         a failed order does not stop the others, its result holds the cause
     */
    public List<OrderResult> processOrdersSync(List<Order> orders) {
        Objects.requireNonNull(orders, "Orders cannot be null");
        return orders.stream()
                .map(this::processSafely)
                .toList();
    }

    /**
     * Processes orders in parallel on a pool of 10 threads and waits for all of them.
     *
     * @return one result per order, in the same order as {@code orders};
     *         a failed order does not stop the others, its result holds the cause
     */
    public List<OrderResult> processOrdersAsync(List<Order> orders) {
        Objects.requireNonNull(orders, "Orders cannot be null");
        ExecutorService executor = Executors.newFixedThreadPool(THREADS_COUNT);
        try {
            List<CompletableFuture<OrderResult>> futures = orders.stream()
                    .map(order -> CompletableFuture.supplyAsync(() -> processSafely(order), executor))
                    .toList();
            return futures.stream()
                    .map(CompletableFuture::join)
                    .toList();
        } finally {
            executor.shutdown();
        }
    }

    /**
     * Processes one order. Stock is changed only if the whole order succeeds.
     *
     * @throws com.shop.exceptions.ProductNotFoundException if a product is not in the repository
     * @throws com.shop.exceptions.OutOfStockException if there is not enough stock
     */
    public Invoice processOrder(Order order) {
        Objects.requireNonNull(order, "Order cannot be null");

        simulateLongOrderProcessing(order);

        synchronized (stockLock) {
            Map<Product, Integer> reservations = reserveStock(order);
            Invoice invoice = invoiceGenerator.generate(order);
            orderRepository.save(order);

            reservations.forEach((product, quantity) -> {
                product.setQuantity(product.getQuantity() - quantity);
                productRepository.save(product);
            });
            return invoice;
        }
    }

    private OrderResult processSafely(Order order) {
        try {
            return OrderResult.success(order, processOrder(order));
        } catch (OrderProcessingException e) {
            return OrderResult.failed(e);
        } catch (RuntimeException e) {
            return OrderResult.failed(new OrderProcessingException(order, "Order processing failed", e));
        }
    }

    private void simulateLongOrderProcessing(Order order) {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextInt(100, 201));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OrderProcessingException(order, "Order processing interrupted", e);
        }
    }

    private Map<Product, Integer> reserveStock(Order order) {
        Map<Product, Integer> reservations = new LinkedHashMap<>();

        order.getItems().forEach((orderedProduct, quantity) -> {
            Long id = orderedProduct.getId();
            Product stored = productRepository.findById(id)
                    .orElseThrow(() -> new ProductNotFoundException(id));
            if (quantity == null || quantity <= 0) {
                throw new IllegalArgumentException("Quantity must be positive: " + quantity);
            }
            if (stored.getQuantity() < quantity) {
                throw new OutOfStockException(id, stored.getQuantity(), quantity);
            }
            reservations.put(stored, quantity);
        });
        return reservations;
    }
}