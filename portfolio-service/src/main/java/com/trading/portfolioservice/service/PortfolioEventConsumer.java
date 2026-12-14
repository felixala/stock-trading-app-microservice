package com.trading.portfolioservice.service;

import com.trading.portfolioservice.entity.Holding;
import com.trading.portfolioservice.repository.HoldingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * @author felixlaura
 **/

@Service
@Slf4j
@RequiredArgsConstructor
public class PortfolioEventConsumer {

    private final HoldingRepository holdingRepository;

    @KafkaListener(topics = "order.executed")
    public void consumerOrderExecuted(@Payload Map<String, Object> payload){

        try{
            String userId = (String) payload.get("userId");
            String symbol = (String) payload.get("symbol");
            String type = (String) payload.get("type");

            int quantity = Integer.parseInt(payload.get("quantity").toString());
            BigDecimal price = new BigDecimal(payload.get("price").toString());

            log.info("Updating portfolio - user: {} {} x {} at {}", userId, symbol, quantity, price);

            if("BUY".equals(type)){
                addHolding(userId, symbol, quantity, price);
            } else if ("SELL".equals(type)) {
                removeHolding(userId, symbol, quantity);
            }
        }
        catch (Exception e){
            log.error("Error updating portfolio: {}", e.getMessage());
        }

    }

    /**
     * Add or update after BUY order.
     * Calculate new average buy price.
     * @param userId
     * @param symbol
     * @param quantity
     * @param price
     */
    private void addHolding(String userId, String symbol, int quantity, BigDecimal price){
        Holding holding = holdingRepository.findByUserIdAndSymbol(userId, symbol)
                .orElse(null);

        if(holding == null){
            // First time buying this stock
            holding = new Holding();
            holding.setUserId(userId);
            holding.setSymbol(symbol);
            holding.setCompanyName(symbol);
            holding.setQuantity(quantity);
            holding.setAverageBuyPrice(price);
            holding.setTotalInvested(price.multiply(new BigDecimal(quantity)));
        }
        else{
            // Already holding this stock - Update average price
            int newQuantity = holding.getQuantity() + quantity;
            BigDecimal newInvested = holding.getTotalInvested().add(price.multiply(BigDecimal.valueOf(quantity)));

            BigDecimal newAvgPrice = newInvested.divide(BigDecimal.valueOf(newQuantity), RoundingMode.HALF_UP);

            holding.setQuantity(newQuantity);
            holding.setTotalInvested(newInvested);
            holding.setAverageBuyPrice(newAvgPrice);
        }

        holdingRepository.save(holding);
        log.info("Holding updated: {} {} shares of {}", userId, holding.getQuantity(), symbol);
    }

    private void removeHolding(String userId, String symbol, int quantity){

        Holding holding = holdingRepository.findByUserIdAndSymbol(userId, symbol)
                .orElseThrow(()->new RuntimeException("Holding not found:" + symbol));

        if(holding.getQuantity() < quantity){
            throw new RuntimeException("Insufficient shares to SELL");
        }

        int newQuantity = holding.getQuantity() - quantity;
        if(newQuantity == 0){
            holdingRepository.delete(holding);
            log.info("Holding removed: {} sold all {} shares", userId, symbol);
        }
        else {
            BigDecimal newInvested = holding.getAverageBuyPrice().multiply(BigDecimal.valueOf(newQuantity));

            holding.setQuantity(newQuantity);
            holding.setTotalInvested(newInvested);

            holdingRepository.save(holding);
            log.info("Holding updated: {} now has {} shared of {}", userId, newQuantity, symbol);
        }
    }

}
