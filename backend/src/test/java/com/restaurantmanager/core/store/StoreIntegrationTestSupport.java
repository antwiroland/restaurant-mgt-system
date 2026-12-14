package com.restaurantmanager.core.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.org.DepartmentEntity;
import com.restaurantmanager.core.hr.org.DepartmentRepository;
import com.restaurantmanager.core.hr.org.StaffCategory;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.access.StoreUserPermissionEntity;
import com.restaurantmanager.core.store.access.StoreUserPermissionRepository;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A small world for store tests: two branches, an admin, a branch manager (approver), a storekeeper, a department
 * requester and a storekeeper in the other branch; a department, units, a category and a central store in branch A.
 */
public abstract class StoreIntegrationTestSupport extends BaseIntegrationTest {
    private static final AtomicInteger SEQ = new AtomicInteger(500);
    protected static final String PIN = "4321";

    @Autowired
    protected BranchRepository branchRepository;
    @Autowired
    protected DepartmentRepository departmentRepository;
    @Autowired
    protected StoreUserPermissionRepository storeGrantRepository;

    protected BranchEntity branchA;
    protected BranchEntity branchB;
    protected UserEntity admin;
    protected UserEntity manager;
    protected UserEntity keeper;
    protected UserEntity requester;
    protected UserEntity keeperB;
    protected UUID department;
    protected UUID pcs;
    protected UUID ctn;
    protected UUID kg;
    protected UUID category;
    protected UUID store;

    @BeforeEach
    void storeWorld() throws Exception {
        branchA = branch("SA");
        branchB = branch("SB");
        admin = staff("Store Admin", Role.ADMIN, null);
        manager = staff("Mavis Manager", Role.MANAGER, branchA);
        keeper = staff("Kofi Keeper", Role.CASHIER, branchA);
        grant(keeper, StorePermission.presets().get("Storekeeper").toArray(StorePermission[]::new));
        // the requester works in the kitchen department, as a chef: kitchen supplies are received by kitchen staff
        requester = staff("Rita Requester", Role.CHEF, branchA);
        requester.setPinHash(passwordEncoder.encode(PIN));
        requester = userRepository.save(requester);
        keeperB = staff("Ben Keeper", Role.CASHIER, branchB);
        grant(keeperB, StorePermission.presets().get("Storekeeper").toArray(StorePermission[]::new));

        DepartmentEntity d = new DepartmentEntity();
        d.setCode("KIT" + SEQ.incrementAndGet());
        d.setName("Kitchen");
        d.setCategory(StaffCategory.KITCHEN);
        d.setBranchId(branchA.getId());
        d.setActive(true);
        department = departmentRepository.save(d).getId();

        pcs = id(postJson("/store/units", Map.of("code", "PCS", "name", "Piece", "allowsDecimal", false), admin).andExpect(status().isOk()));
        ctn = id(postJson("/store/units", Map.of("code", "CTN", "name", "Carton", "allowsDecimal", false), admin).andExpect(status().isOk()));
        kg = id(postJson("/store/units", Map.of("code", "KG", "name", "Kilogram", "allowsDecimal", true), admin).andExpect(status().isOk()));
        category = id(postJson("/store/categories", Map.of("code", "KEQUIP", "name", "Kitchen equipment"), admin).andExpect(status().isOk()));

        Map<String, Object> s = new LinkedHashMap<>();
        s.put("code", "CS-A");
        s.put("name", "Central Store A");
        s.put("branchId", branchA.getId());
        s.put("storeType", "CENTRAL");
        s.put("keeperUserId", keeper.getId());
        store = id(postJson("/store/stores", s, admin).andExpect(status().isOk()));
    }

    // ------------------------------------------------------------ world helpers

    protected BranchEntity branch(String code) {
        return branchRepository.findAll().stream().filter(b -> b.getCode().equals(code)).findFirst().orElseGet(() -> {
            BranchEntity branch = new BranchEntity();
            branch.setCode(code);
            branch.setName("Branch " + code);
            branch.setActive(true);
            return branchRepository.save(branch);
        });
    }

    protected UserEntity staff(String name, Role role, BranchEntity branch) {
        int n = SEQ.incrementAndGet();
        UserEntity user = createUser(name, "+23356" + String.format("%07d", n), "st" + n + "@x.com", "secret123", role);
        if (branch != null) {
            user.setBranch(branch);
            user = userRepository.save(user);
        }
        return user;
    }

    protected void grant(UserEntity user, StorePermission... permissions) {
        for (StorePermission permission : permissions) {
            storeGrantRepository.save(new StoreUserPermissionEntity(user.getId(), permission, null));
        }
    }

    protected UUID item(String sku, String classification, UUID baseUnit, Double cost) throws Exception {
        return item(sku, classification, baseUnit, cost, List.of());
    }

    protected UUID item(String sku, String classification, UUID baseUnit, Double cost, List<Map<String, Object>> units) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sku", sku);
        body.put("name", "Item " + sku);
        body.put("categoryId", category);
        body.put("baseUnitId", baseUnit);
        body.put("units", units);
        body.put("costPrice", cost);
        body.put("reorderLevel", 5);
        body.put("classification", classification);
        JsonNode node = json(postJson("/store/items", body, admin).andExpect(status().isOk()));
        return UUID.fromString(node.at("/item/id").asText());
    }

    protected void opening(UUID itemId, double qty) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("storeId", store);
        body.put("itemId", itemId);
        body.put("quantity", qty);
        body.put("note", "Opening count");
        postJson("/store/stock/opening", body, keeper).andExpect(status().isOk());
    }

    /** Creates and submits a requisition from the requester for the given item quantities. */
    protected JsonNode requisition(Object... itemQty) throws Exception {
        List<Map<String, Object>> lines = new ArrayList<>();
        for (int i = 0; i < itemQty.length; i += 2) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("itemId", itemQty[i]);
            line.put("quantity", itemQty[i + 1]);
            lines.add(line);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("storeId", store);
        body.put("departmentId", department);
        body.put("purpose", "Weekend service");
        body.put("lines", lines);
        body.put("submit", true);
        return json(postJson("/store/requisitions", body, requester).andExpect(status().isOk()));
    }

    /** Approves every line in full. */
    protected JsonNode approve(JsonNode req) throws Exception {
        List<Map<String, Object>> lines = new ArrayList<>();
        req.get("lines").forEach(l -> lines.add(Map.of("lineId", l.get("id").asText(), "approvedQuantity", l.get("requestedQty").decimalValue())));
        return json(postJson("/store/requisitions/" + req.at("/summary/id").asText() + "/approve",
                Map.of("lines", lines, "comment", "OK"), manager).andExpect(status().isOk()));
    }

    protected ResultActions issue(JsonNode req, String key, UserEntity by, double... quantities) throws Exception {
        List<Map<String, Object>> lines = new ArrayList<>();
        for (int i = 0; i < quantities.length; i++) {
            lines.add(Map.of("lineId", req.get("lines").get(i).get("id").asText(), "quantity", quantities[i]));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestKey", key);
        body.put("recipientUserId", requester.getId());
        body.put("lines", lines);
        return postJson("/store/requisitions/" + req.at("/summary/id").asText() + "/issue", body, by);
    }

    protected JsonNode balance(UUID itemId) throws Exception {
        JsonNode page = json(getJson("/store/balances?storeId=" + store + "&q=" + sku(itemId), keeper).andExpect(status().isOk()));
        for (JsonNode b : page.get("items")) {
            if (b.get("itemId").asText().equals(itemId.toString())) return b;
        }
        return null;
    }

    private String sku(UUID itemId) throws Exception {
        return json(getJson("/store/items/" + itemId, keeper).andExpect(status().isOk())).at("/item/sku").asText();
    }

    protected static String signature() throws Exception {
        BufferedImage img = new BufferedImage(300, 100, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(3));
        g.drawLine(20, 70, 90, 20);
        g.drawLine(90, 20, 150, 80);
        g.drawLine(150, 80, 260, 30);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    // ------------------------------------------------------------ HTTP helpers

    protected String bearer(UserEntity user) {
        return "Bearer " + accessToken(user);
    }

    protected ResultActions getJson(String path, UserEntity user) throws Exception {
        return mockMvc.perform(get(path).header("Authorization", bearer(user)));
    }

    protected ResultActions postJson(String path, Object body, UserEntity user) throws Exception {
        return mockMvc.perform(post(path).header("Authorization", bearer(user))
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
    }

    protected ResultActions putJson(String path, Object body, UserEntity user) throws Exception {
        return mockMvc.perform(put(path).header("Authorization", bearer(user))
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
    }

    protected JsonNode json(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    protected UUID id(ResultActions result) throws Exception {
        return UUID.fromString(json(result).get("id").asText());
    }
}
