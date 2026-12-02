package com.strivacity.android.pushnotification;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.strivacity.android.pushnotification.fakes.FakePushNotificationStorage;
import com.strivacity.android.pushnotification.net.CustomRequestHeaderProvider;
import com.strivacity.android.pushnotification.net.NetworkConfiguration;
import java.util.Collections;
import java.util.Map;
import org.junit.Test;

/** Exercises the custom request header API as a Java caller sees it. */
public class NetworkConfigurationJavaTest {
    @Test
    public void networkConfigurationHasNoProviderByDefault() {
        assertNull(new NetworkConfiguration().getCustomRequestHeaderProvider());
    }

    @Test
    public void networkConfigurationAcceptsALambdaProvider() {
        CustomRequestHeaderProvider provider =
                (url, method, body) -> Collections.singletonMap("x-url", url + " " + method);

        NetworkConfiguration configuration = new NetworkConfiguration(provider);

        Map<String, String> headers =
                configuration
                        .getCustomRequestHeaderProvider()
                        .provide("https://a.example", "GET", null);
        assertEquals("https://a.example GET", headers.get("x-url"));
    }

    @Test
    public void pushNotificationCanBeBuiltWithOrWithoutANetworkConfiguration() {
        FakePushNotificationStorage storage = new FakePushNotificationStorage();

        assertNotNull(new PushNotification(storage));
        assertNotNull(new PushNotification(storage, null, new NetworkConfiguration()));
        assertNotNull(
                new PushNotification(
                        storage,
                        null,
                        new NetworkConfiguration((url, method, body) -> Collections.emptyMap())));
    }
}
