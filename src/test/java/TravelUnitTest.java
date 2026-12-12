import com.travel.adapter.PublicApiAdapters;
import com.travel.builder.TravelAdvisoryBuilder;
import com.travel.factory.NotificationChannelFactory;
import com.travel.observer.AlertSubject;
import com.travel.singleton.HttpClientProvider;
import com.travel.strategy.RiskScoringStrategy;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class TravelUnitTest {

    @Test
    void testStrategyAndBuilder() {
        RiskScoringStrategy strategy = new RiskScoringStrategy.StandardRiskStrategy();
        String json = strategy.evaluate("Phoenix", 42.0, 65.0, 1.0);
        assertTrue(json.contains("\"riskLevel\":\"HIGH\""));
        assertTrue(json.contains("\"riskScore\":95"));

        String custom = new TravelAdvisoryBuilder()
                .city("Paris")
                .riskScore(10)
                .riskLevel("LOW")
                .toJson();
        assertTrue(custom.contains("\"city\":\"Paris\""));
    }

    @Test
    void testSingletonHttpClient() {
        assertSame(HttpClientProvider.getInstance(), HttpClientProvider.getInstance());
    }

    @Test
    void testFactoryAndObserver() {
        AlertSubject subject = new AlertSubject();
        AlertSubject.ChannelDispatchObserver listener = new AlertSubject.ChannelDispatchObserver();
        subject.addObserver(listener);

        subject.publish("{\"channel\":\"SMS\",\"city\":\"Tokyo\"}");
        subject.publish("{\"channel\":\"PUSH\",\"city\":\"Paris\"}");
        assertEquals(2, listener.dispatchedLog.size());
        assertTrue(listener.dispatchedLog.get(0).startsWith("[SMS ALERT]"));
        assertTrue(NotificationChannelFactory.createChannel("EMAIL").format("hi").startsWith("[EMAIL ALERT]"));
    }

    @Test
    void testAdapterExtraction() {
        double temp = PublicApiAdapters.extractDouble(
                "{\"current_weather\":{\"temperature\":18.4}}", "temperature", 0.0);
        assertEquals(18.4, temp, 0.001);
    }
}