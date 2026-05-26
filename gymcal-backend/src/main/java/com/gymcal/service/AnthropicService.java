package com.gymcal.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymcal.dto.FoodDTOs;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class AnthropicService {

    @Value("${anthropic.api.key}")
    private String apiKey;

    @Value("${anthropic.api.url}")
    private String apiUrl;

    @Value("${anthropic.api.model}")
    private String model;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .build();

    /**
     * Analyze food nutrition using Claude AI
     */
    public FoodDTOs.NutritionInfo analyzeFoodNutrition(String foodName, double quantityGrams) {
        try {
            String prompt = buildNutritionPrompt(foodName, quantityGrams);

            Map<String, Object> requestBody = Map.of(
                    "model", model,
                    "max_tokens", 1024,
                    "messages", List.of(
                            Map.of(
                                    "role", "user",
                                    "content", prompt
                            )
                    )
            );

            String requestJson = objectMapper.writeValueAsString(requestBody);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .header("Content-Type", "application/json")
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson))
                    .timeout(Duration.ofSeconds(60))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                return parseNutritionResponse(response.body(), foodName, quantityGrams);
            } else {
                log.error("Anthropic API error: {} - {}", response.statusCode(), response.body());
                return buildErrorResponse("AI service temporarily unavailable. Please try again.");
            }

        } catch (Exception e) {
            log.error("Error calling Anthropic API", e);
            return buildErrorResponse("Failed to analyze food: " + e.getMessage());
        }
    }

    private String buildNutritionPrompt(String foodName, double quantityGrams) {
        return String.format("""
                You are a professional nutritionist. Analyze the nutritional content of the following food item.
                
                Food: %s
                Quantity: %.0f grams
                
                Provide ONLY a JSON response (no markdown, no explanation) with this exact structure:
                {
                  "foodName": "standardized food name",
                  "quantityGrams": %.0f,
                  "calories": <number>,
                  "proteinGrams": <number>,
                  "carbsGrams": <number>,
                  "fatGrams": <number>,
                  "fiberGrams": <number>,
                  "summary": "Brief 1-line nutrition summary"
                }
                
                Rules:
                - All numbers should be realistic nutritional values
                - Round to 1 decimal place
                - If the food is ambiguous, use the most common version
                - calories must match macro calculations (protein*4 + carbs*4 + fat*9 ≈ calories)
                """, foodName, quantityGrams, quantityGrams);
    }

    private FoodDTOs.NutritionInfo parseNutritionResponse(String responseBody, String foodName, double quantityGrams) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String content = root.path("content").get(0).path("text").asText();

            // Clean up any potential markdown
            content = content.trim();
            if (content.startsWith("```")) {
                content = content.replaceAll("```json\\s*", "").replaceAll("```\\s*", "").trim();
            }

            JsonNode nutritionData = objectMapper.readTree(content);

            return FoodDTOs.NutritionInfo.builder()
                    .foodName(nutritionData.path("foodName").asText(foodName))
                    .quantityGrams(quantityGrams)
                    .calories(nutritionData.path("calories").asDouble())
                    .proteinGrams(nutritionData.path("proteinGrams").asDouble())
                    .carbsGrams(nutritionData.path("carbsGrams").asDouble())
                    .fatGrams(nutritionData.path("fatGrams").asDouble())
                    .fiberGrams(nutritionData.path("fiberGrams").asDouble())
                    .aiAnalysis(nutritionData.path("summary").asText())
                    .success(true)
                    .build();

        } catch (Exception e) {
            log.error("Error parsing nutrition response: {}", responseBody, e);
            return buildErrorResponse("Could not parse nutrition data. Please try again.");
        }
    }

    private FoodDTOs.NutritionInfo buildErrorResponse(String message) {
        return FoodDTOs.NutritionInfo.builder()
                .success(false)
                .errorMessage(message)
                .build();
    }
}
