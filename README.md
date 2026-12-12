Context: This is a distributed application that is a travel advisory that will pull live temperature/wind from Open-Meteo and the USD exchange rate from Frankfurter, forward those to the AdvisoryWorkerServer for risk scoring, and return a JSON advisory to the client given that they provide a city, coordinates, and a target currency. This provides a real-time travel advisory to the client.


Requirements: For this application we needed to include at least one call to an open public API, one REST API that we create, and one message broker: Apache Kafka or RabbitMQ. We also need to include seven design patterns in our refactored code.


Design Patterns: The different design patterns used in this application are Strategy, Factory, Observer, Builder, Adapter, Singleton, and Facade.

1. Strategy: Appears in the RiskScoringStrategy interface and the StandardRiskStrategy class. It separates the risk-scoring algorithm from the AdvisoryWorkerServer. This allows another risk-scoring algorithm to be added later without changing the worker's request-handling code.
2. Factory: Appears in NotificationChannelFactory. It centralizes the creation of notification channels based on the alert payload. The notification worker does not need to know how each SMS, PUSH, or EMAIL channel is created; it only asks the factory for the appropriate channel.
3. Observer: Appears in AlertSubject. The notification worker publishes received RabbitMQ alerts to the subject, and registered observers react to those alerts. ChannelDispatchObserver receives the event and formats the alert independently of the message-polling logic.
4. Builder: Appears in TravelAdvisoryBuilder. It separates the construction of the travel-advisory JSON from the risk-scoring algorithm. The worker can set the city, score, risk level, exchange rate, and recommendation through a readable chain of builder methods.
5. Adapter: Appears in PublicApiAdapters, specifically OpenMeteoAdapter and FrankfurterFxAdapter. These classes adapt the response formats of the external weather and currency APIs to the application's WeatherProvider and FxRateProvider interfaces. This keeps the rest of the application independent of the external APIs.
6. Singleton: Appears in HttpClientProvider. It creates and shares one configured Java HttpClient instance throughout the application. The gateway, worker, adapters, and notification worker can all use the same client configuration without creating a separate client each time.
7. Facade: Appears in AdvisoryGatewayFacade. It provides the gateway with a simple interface for obtaining travel advisories and publishing alerts. The facade coordinates external API calls, communication with the advisory worker, and communication with RabbitMQ, while GatewayServer only has to handle HTTP requests and responses.


Refactoring
- Before: The application could be implemented as one monolithic service containing the HTTP endpoints, external API calls, risk-scoring logic, JSON construction, notification formatting, and message handling in the same application. A change to one responsibility would require modifying or redeploying the entire system. The gateway would also need to know the details of the risk calculation and notification process.
- After: The application was separated into a gateway service, an advisory worker service, and a notification worker. The gateway communicates with the worker over HTTP, while RabbitMQ provides asynchronous communication for alerts. The design patterns separate the individual responsibilities: adapters handle external APIs, the strategy handles risk scoring, the builder creates advisory responses, the factory selects notification channels, the observer distributes alert events, the singleton manages the shared HTTP client, and the facade provides a clean gateway API. This structure makes the application easier to understand, test, and maintain. Each service can also be changed or scaled independently.
