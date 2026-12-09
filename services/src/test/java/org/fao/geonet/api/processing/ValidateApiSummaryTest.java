package org.fao.geonet.api.processing;

import jeeves.constants.Jeeves;
import jeeves.server.UserSession;
import jeeves.server.context.ServiceContext;
import jeeves.server.dispatchers.ServiceManager;
import org.fao.geonet.ApplicationContextHolder;
import org.fao.geonet.api.tools.i18n.LanguageUtils;
import org.fao.geonet.domain.Metadata;
import org.fao.geonet.domain.Pair;
import org.fao.geonet.events.history.RecordValidationTriggeredEvent;
import org.fao.geonet.kernel.AccessManager;
import org.fao.geonet.kernel.XmlSerializer;
import org.fao.geonet.kernel.datamanager.IMetadataUtils;
import org.fao.geonet.kernel.datamanager.IMetadataValidator;
import org.fao.geonet.kernel.search.index.BatchOpsMetadataReindexer;
import org.fao.geonet.kernel.setting.SettingManager;
import org.fao.geonet.utils.Xml;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class ValidateApiSummaryTest {
    private static final String SCHEMA = "iso19139";
    private static final String XSD_ERROR =
        "<geonet:xsderrors><geonet:error><geonet:message>Invalid XML</geonet:message>"
            + "</geonet:error></geonet:xsderrors>";

    private final ValidateApi api = new ValidateApi();
    private final ConfigurableApplicationContext applicationContext = mock(ConfigurableApplicationContext.class);
    private final UserSession userSession = new UserSession();

    @Before
    public void setUp() throws Exception {
        ServiceContext serviceContext = mock(ServiceContext.class);
        when(serviceContext.getLanguage()).thenReturn("eng");
        LanguageUtils languageUtils = mock(LanguageUtils.class);
        when(languageUtils.getIso3langCode(any())).thenReturn("eng");
        ServiceManager serviceManager = mock(ServiceManager.class);
        when(serviceManager.createServiceContext(eq("Api"), eq("eng"), any())).thenReturn(serviceContext);
        when(applicationContext.getBean(LanguageUtils.class)).thenReturn(languageUtils);
        when(applicationContext.getBean(ServiceManager.class)).thenReturn(serviceManager);

        api.metadataRepository = mock(IMetadataUtils.class);
        api.metadataUtils = api.metadataRepository;
        when(applicationContext.getBean(IMetadataUtils.class)).thenReturn(api.metadataUtils);
        api.validator = mock(IMetadataValidator.class);
        api.xmlSerializer = mock(XmlSerializer.class);
        api.settingManager = mock(SettingManager.class);
        api.accessMan = mock(AccessManager.class);
        when(api.accessMan.canEdit(eq(serviceContext), anyString())).thenReturn(true);
    }

    @Test
    public void recordWithAnErrorAndAWarningIsOnlyCountedAsInvalid() throws Exception {
        String uuid = addRecord(1, schematronFailure("REQUIRED", "required-rule", "Required field missing")
            + schematronFailure("REPORT_ONLY", "optional-rule", "Optional field missing"), "");

        validate(uuid)
            .andExpect(jsonPath("$.numberOfRecords").value(1))
            .andExpect(jsonPath("$.numberOfRecordsProcessed").value(1))
            .andExpect(jsonPath("$.numberOfValidRecords").value(0))
            .andExpect(jsonPath("$.numberOfInvalidRecords").value(1))
            .andExpect(jsonPath("$.numberOfRecordsWithValidationWarnings").value(1))
            .andExpect(jsonPath("$.validMetadata['1']").doesNotExist())
            .andExpect(jsonPath("$.invalidMetadata['1'].uuid").value(uuid))
            .andExpect(jsonPath("$.metadataWithWarnings['1'].uuid").value(uuid))
            .andExpect(jsonPath("$.validationErrors['1'][0].schematron").value("required-rule"))
            .andExpect(jsonPath("$.validationErrors['1'][0].messages.pattern[0]").value("Required field missing"))
            .andExpect(jsonPath("$.validationWarnings['1'][0].schematron").value("optional-rule"))
            .andExpect(jsonPath("$.validationWarnings['1'][0].messages.pattern[0]").value("Optional field missing"));
        assertHistory(Map.of(1L, "0"));
    }

    @Test
    public void batchClassifiesEachRecordByItsOwnErrors() throws Exception {
        String warningOnly = addRecord(1, schematronFailure("REPORT_ONLY", "optional-rule", "Warning"), "");
        String requiredOnly = addRecord(2, schematronFailure("REQUIRED", "required-rule", "Error"), "");
        String xsdOnly = addRecord(3, "", XSD_ERROR);
        String clean = addRecord(4, "", "");

        validate(warningOnly, requiredOnly, xsdOnly, clean)
            .andExpect(jsonPath("$.numberOfRecords").value(4))
            .andExpect(jsonPath("$.numberOfRecordsProcessed").value(4))
            .andExpect(jsonPath("$.numberOfValidRecords").value(2))
            .andExpect(jsonPath("$.numberOfInvalidRecords").value(2))
            .andExpect(jsonPath("$.numberOfRecordsWithValidationWarnings").value(1))
            .andExpect(jsonPath("$.validMetadata['1'].uuid").value(warningOnly))
            .andExpect(jsonPath("$.validMetadata['4'].uuid").value(clean))
            .andExpect(jsonPath("$.invalidMetadata['2'].uuid").value(requiredOnly))
            .andExpect(jsonPath("$.invalidMetadata['3'].uuid").value(xsdOnly))
            .andExpect(jsonPath("$.metadataWithWarnings['1'].uuid").value(warningOnly))
            .andExpect(jsonPath("$.validationErrors['3'][0].schematron").value("XSD"));
        assertHistory(Map.of(1L, "1", 2L, "0", 3L, "0", 4L, "1"));
    }

    private String addRecord(int id, String schematronFailures, String xsdErrors) throws Exception {
        String uuid = new UUID(0, id).toString();
        Metadata record = new Metadata();
        record.setId(id).setUuid(uuid);
        record.getDataInfo().setSchemaId(SCHEMA);
        doReturn(List.of(record)).when(api.metadataRepository).findAllByUuid(uuid);

        String report = "<geonet:report xmlns:geonet='http://www.fao.org/geonetwork'"
            + " xmlns:svrl='http://purl.oclc.org/dsdl/svrl'>" + xsdErrors
            + "<geonet:schematronerrors>" + schematronFailures + "</geonet:schematronerrors></geonet:report>";
        when(api.validator.doValidate(userSession, SCHEMA, Integer.toString(id), null, "eng", false))
            .thenReturn(Pair.read(Xml.loadString(report, false), ""));
        return uuid;
    }

    private static String schematronFailure(String requirement, String rule, String message) {
        return "<geonet:report geonet:required='" + requirement + "' geonet:rule='" + rule + "'>"
            + "<svrl:schematron-output><svrl:active-pattern name='pattern'/><svrl:fired-rule/>"
            + "<svrl:failed-assert><svrl:text>" + message + "</svrl:text></svrl:failed-assert>"
            + "</svrl:schematron-output></geonet:report>";
    }

    private ResultActions validate(String... uuids) throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(Jeeves.Elem.SESSION, userSession);
        try (MockedStatic<ApplicationContextHolder> context = mockStatic(ApplicationContextHolder.class);
             MockedConstruction<BatchOpsMetadataReindexer> reindexer = mockConstruction(BatchOpsMetadataReindexer.class)) {
            context.when(ApplicationContextHolder::get).thenReturn(applicationContext);
            return MockMvcBuilders.standaloneSetup(api).build()
                .perform(put("/srv/api/records/validate").param("uuids", uuids)
                    .session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated());
        }
    }

    private void assertHistory(Map<Long, String> expected) {
        ArgumentCaptor<RecordValidationTriggeredEvent> events = ArgumentCaptor.forClass(RecordValidationTriggeredEvent.class);
        verify(applicationContext, times(expected.size())).publishEvent(events.capture());
        assertEquals(expected, events.getAllValues().stream().collect(Collectors.toMap(
            RecordValidationTriggeredEvent::getMdId, RecordValidationTriggeredEvent::getCurrentState)));
    }
}
