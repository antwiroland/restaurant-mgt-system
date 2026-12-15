package com.restaurantmanager.core.order.edit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OrderChangeSummaryTest {
    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode json(String value) throws Exception {
        return mapper.readTree(value.replace('\'', '"'));
    }

    @Test
    void describesAddedChangedRemovedAndNotes() throws Exception {
        JsonNode before = json("{'items':[{'itemId':'a','name':'Jollof','quantity':1,'notes':null,'options':[]},"
                + "{'itemId':'b','name':'Kelewele','quantity':2,'notes':'spicy','options':[]},"
                + "{'itemId':'c','name':'Waakye','quantity':1,'notes':null,'options':['Egg']}],'promoCode':'BIG5'}");
        JsonNode after = json("{'items':[{'itemId':'a','name':'Jollof','quantity':3,'notes':'no pepper','options':[]},"
                + "{'itemId':'b','name':'Kelewele','quantity':2,'notes':null,'options':[]},"
                + "{'itemId':'d','name':'Juice','quantity':1,'notes':null,'options':['Large']}],'promoCode':null}");

        assertThat(OrderChangeSummary.describe(before, after)).containsExactly(
                "Jollof 1→3",
                "Jollof: note \"no pepper\"",
                "Kelewele: note removed",
                "+1 Juice (Large)",
                "removed Waakye (Egg)",
                "promo BIG5 removed");
    }

    @Test
    void emptyChangeReadsAsNoItemChanges() throws Exception {
        JsonNode same = json("{'items':[{'itemId':'a','name':'Jollof','quantity':1,'options':[]}]}");
        assertThat(OrderChangeSummary.text(OrderChangeSummary.describe(same, same))).isEqualTo("No item changes");
        assertThat(OrderChangeSummary.text(List.of("+1 Juice", "removed Jollof"))).isEqualTo("+1 Juice · removed Jollof");
    }
}
