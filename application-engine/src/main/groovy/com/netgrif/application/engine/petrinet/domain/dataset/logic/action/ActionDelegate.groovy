package com.netgrif.application.engine.petrinet.domain.dataset.logic.action

import com.netgrif.application.engine.AsyncRunner
import com.netgrif.application.engine.adapter.spring.petrinet.service.ProcessRoleService
import com.netgrif.application.engine.adapter.spring.utils.PaginationProperties
import com.netgrif.application.engine.adapter.spring.workflow.domain.QCase
import com.netgrif.application.engine.adapter.spring.workflow.domain.QTask
import com.netgrif.application.engine.auth.service.AuthorityService
import com.netgrif.application.engine.auth.service.GroupService
import com.netgrif.application.engine.auth.service.UserDetailsServiceImpl
import com.netgrif.application.engine.auth.service.UserService
import com.netgrif.application.engine.auth.service.interfaces.IRegistrationService
import com.netgrif.application.engine.auth.web.requestbodies.NewUserRequest
import com.netgrif.application.engine.configuration.ApplicationContextProvider
import com.netgrif.application.engine.configuration.properties.FilterConfigurationProperties
import com.netgrif.application.engine.configuration.properties.MailConfigurationProperties
import com.netgrif.application.engine.configuration.properties.SecurityConfigurationProperties
import com.netgrif.application.engine.elastic.service.interfaces.IElasticCaseService
import com.netgrif.application.engine.elastic.service.interfaces.IElasticTaskService
import com.netgrif.application.engine.elastic.web.requestbodies.CaseSearchRequest
import com.netgrif.application.engine.elastic.web.requestbodies.ElasticTaskSearchRequest
import com.netgrif.application.engine.export.configuration.ExportConfiguration
import com.netgrif.application.engine.export.domain.ExportDataConfig
import com.netgrif.application.engine.export.service.interfaces.IExportService
import com.netgrif.application.engine.files.IStorageResolverService
import com.netgrif.application.engine.files.interfaces.IStorageService
import com.netgrif.application.engine.impersonation.service.interfaces.IImpersonationService
import com.netgrif.application.engine.importer.service.FieldFactory
import com.netgrif.application.engine.integration.modules.ModuleHolder
import com.netgrif.application.engine.mail.domain.MailDraft
import com.netgrif.application.engine.mail.interfaces.IMailAttemptService
import com.netgrif.application.engine.mail.interfaces.IMailService
import com.netgrif.application.engine.objects.annotations.Authorize
import com.netgrif.application.engine.objects.auth.domain.AbstractUser
import com.netgrif.application.engine.objects.auth.domain.ActorTransformer
import com.netgrif.application.engine.objects.auth.domain.Authority
import com.netgrif.application.engine.objects.auth.dto.AuthoritySearchDto
import com.netgrif.application.engine.menu.services.interfaces.DashboardItemService
import com.netgrif.application.engine.menu.services.interfaces.DashboardManagementService
import com.netgrif.application.engine.menu.services.interfaces.IMenuItemService
import com.netgrif.application.engine.objects.auth.domain.Group
import com.netgrif.application.engine.objects.auth.domain.LoggedUser
import com.netgrif.application.engine.objects.auth.domain.QGroup
import com.netgrif.application.engine.objects.petrinet.domain.I18nString
import com.netgrif.application.engine.objects.petrinet.domain.PetriNet
import com.netgrif.application.engine.objects.petrinet.domain.Transition
import com.netgrif.application.engine.objects.petrinet.domain.dataset.*
import com.netgrif.application.engine.objects.petrinet.domain.dataset.logic.ChangedField
import com.netgrif.application.engine.objects.petrinet.domain.dataset.logic.FieldBehavior
import com.netgrif.application.engine.objects.petrinet.domain.dataset.logic.action.Action
import com.netgrif.application.engine.objects.petrinet.domain.dataset.logic.validation.DynamicValidation
import com.netgrif.application.engine.objects.petrinet.domain.dataset.logic.validation.Validation
import com.netgrif.application.engine.objects.petrinet.domain.roles.ProcessRole
import com.netgrif.application.engine.objects.petrinet.domain.version.Version
import com.netgrif.application.engine.objects.utils.MenuItemUtils
import com.netgrif.application.engine.objects.workflow.domain.Case
import com.netgrif.application.engine.objects.workflow.domain.Task
import com.netgrif.application.engine.objects.workflow.domain.eventoutcomes.EventOutcome
import com.netgrif.application.engine.objects.workflow.domain.eventoutcomes.caseoutcomes.ChangeCasePropertyOutcome
import com.netgrif.application.engine.objects.workflow.domain.eventoutcomes.caseoutcomes.CreateCaseEventOutcome
import com.netgrif.application.engine.objects.workflow.domain.eventoutcomes.caseoutcomes.DeleteCaseEventOutcome
import com.netgrif.application.engine.objects.workflow.domain.eventoutcomes.dataoutcomes.GetDataEventOutcome
import com.netgrif.application.engine.objects.workflow.domain.eventoutcomes.dataoutcomes.SetDataEventOutcome
import com.netgrif.application.engine.objects.workflow.domain.eventoutcomes.taskoutcomes.AssignTaskEventOutcome
import com.netgrif.application.engine.objects.workflow.domain.eventoutcomes.taskoutcomes.FinishTaskEventOutcome
import com.netgrif.application.engine.objects.workflow.domain.eventoutcomes.taskoutcomes.TaskEventOutcome
import com.netgrif.application.engine.objects.workflow.domain.menu.FilterBody
import com.netgrif.application.engine.objects.workflow.domain.menu.MenuItemBody
import com.netgrif.application.engine.objects.workflow.domain.menu.MenuItemConstants
import com.netgrif.application.engine.objects.workflow.domain.menu.configurations.TabbedCaseViewBody
import com.netgrif.application.engine.objects.workflow.domain.menu.configurations.TabbedSingleTaskViewBody
import com.netgrif.application.engine.objects.workflow.domain.menu.configurations.TabbedTaskViewBody
import com.netgrif.application.engine.objects.workflow.domain.menu.configurations.ViewBody
import com.netgrif.application.engine.objects.workflow.domain.menu.dashboard.DashboardItemBody
import com.netgrif.application.engine.objects.workflow.domain.menu.dashboard.DashboardManagementBody
import com.netgrif.application.engine.pdf.generator.config.PdfResourceConfigurationProperties
import com.netgrif.application.engine.pdf.generator.service.interfaces.IPdfGenerator
import com.netgrif.application.engine.petrinet.domain.dataset.logic.action.expando.DelegateExpando
import com.netgrif.application.engine.petrinet.service.interfaces.IPetriNetService
import com.netgrif.application.engine.plugin.meta.PluginHolder
import com.netgrif.application.engine.startup.ImportHelper
import com.netgrif.application.engine.startup.runner.DefaultFiltersRunner
import com.netgrif.application.engine.startup.runner.FilterRunner
import com.netgrif.application.engine.startup.runner.MenuProcessRunner
import com.netgrif.application.engine.utils.FullPageRequest
import com.netgrif.application.engine.workflow.params.CreateCaseParams
import com.netgrif.application.engine.workflow.params.DeleteCaseParams
import com.netgrif.application.engine.workflow.params.TaskParams
import com.netgrif.application.engine.workflow.service.FileFieldInputStream
import com.netgrif.application.engine.workflow.service.InitValueExpressionEvaluator
import com.netgrif.application.engine.workflow.scheduler.TimeTriggerSchedulingService
import com.netgrif.application.engine.workflow.service.TaskService
import com.netgrif.application.engine.workflow.service.interfaces.*
import com.netgrif.application.engine.workflow.web.responsebodies.MessageResource
import com.netgrif.application.engine.workflow.web.responsebodies.TaskReference
import com.querydsl.core.types.Predicate
import groovy.transform.NamedVariant
import org.bson.types.ObjectId
import org.quartz.Scheduler
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.FileSystemResource
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import com.netgrif.application.engine.objects.utils.Nullable
import org.springframework.data.util.Pair

import java.time.LocalDateTime
import java.time.ZoneId
import java.util.stream.Collectors

/**
 * ActionDelegate class contains Actions API methods.
 */
@SuppressWarnings(["GrMethodMayBeStatic", "GroovyUnusedDeclaration"])
class ActionDelegate extends DelegateExpando {

    static final Logger log = LoggerFactory.getLogger(ActionDelegate)

    private static final String FILTER_FIELD_I18N_FILTER_NAME = "i18n_filter_name"

    static final String UNCHANGED_VALUE = "unchangedooo"
    static final String ALWAYS_GENERATE = "always"
    static final String ONCE_GENERATE = "once"
    static final String TRANSITIONS = "transitions"
    public static final String GLOBAL_ROLE = "GLOBAL_ROLE"

    @Autowired
    MailConfigurationProperties mailProperties

    @Autowired
    FilterConfigurationProperties filterConfigurationProperties

    @Autowired
    FieldFactory fieldFactory

    @Autowired
    TaskService taskService

    @Autowired
    IDataService dataService

    @Autowired
    IWorkflowService workflowService

    @Autowired
    UserService userService

    @Autowired
    IPetriNetService petriNetService

    @Autowired
    AsyncRunner async

    @Autowired
    IPdfGenerator pdfGenerator

    @Autowired
    IMailService mailService

    @Autowired
    GroupService groupService

    @Autowired
    AuthorityService authorityService

    @Autowired
    ProcessRoleService processRoleService

    @Autowired
    IRegistrationService registrationService

    @Autowired
    IMailAttemptService mailAttemptService

    @Autowired
    UserDetailsServiceImpl userDetailsService

    @Autowired
    IDataValidationExpressionEvaluator dataValidationExpressionEvaluator

    @Autowired
    InitValueExpressionEvaluator initValueExpressionEvaluator

    @Autowired
    Scheduler scheduler

    @Autowired
    IUserFilterSearchService filterSearchService

    @Autowired
    IConfigurableMenuService configurableMenuService

    @Autowired
    IMenuImportExportService menuImportExportService

    @Autowired
    IFilterImportExportService filterImportExportService

    @Autowired
    IExportService exportService

    @Autowired
    IElasticCaseService elasticCaseService

    @Autowired
    IElasticTaskService elasticTaskService

    @Autowired
    ExportConfiguration exportConfiguration

    @Autowired
    IImpersonationService impersonationService

    @Autowired
    SecurityConfigurationProperties securityProperties

    @Autowired
    IMenuItemService menuItemService

    @Autowired
    DashboardManagementService dashboardManagementService

    @Autowired
    DashboardItemService dashboardItemService

    @Autowired
    IStorageResolverService storageResolverService

    @Autowired
    PaginationProperties paginationProperties

    @Autowired
    TimeTriggerSchedulingService timeTriggerSchedulingService

    FrontendActionOutcome Frontend

    ModuleHolder NaeModule

    PluginHolder Plugin

    /**
     * Reference of case and task in which current action is taking place.
     */
    Case useCase
    Optional<Task> task
    Map<String, String> params
    def map = [:]
    Action action
    FieldActionsRunner actionsRunner
    List<EventOutcome> outcomes

    private int pendingAsyncExecutions
    private boolean executionFinished
    private boolean executionStateCleared

    def init(Action action, Case useCase, Optional<Task> task, FieldActionsRunner actionsRunner, Map<String, String> params = [:]) {
        this.action = action
        this.useCase = useCase
        this.task = task
        this.params = params
        this.actionsRunner = actionsRunner
        this.initFieldsMap(action.fieldIds)
        this.initTransitionsMap(action.transitionIds)
        this.outcomes = new ArrayList<>()
        this.Frontend = new FrontendActionOutcome(this.useCase, this.task, this.outcomes)
        this.NaeModule = new ModuleHolder()
        this.Plugin = new PluginHolder()
    }

    synchronized void retainForAsyncExecution() {
        if (executionStateCleared) {
            throw new IllegalStateException("Action execution state has already been cleared")
        }
        pendingAsyncExecutions++
    }

    synchronized void releaseAfterAsyncExecution() {
        if (pendingAsyncExecutions == 0) {
            throw new IllegalStateException("No asynchronous action execution is pending")
        }
        pendingAsyncExecutions--
        clearExecutionStateIfPossible()
    }

    synchronized void clearAfterExecution() {
        executionFinished = true
        clearExecutionStateIfPossible()
    }

    private void clearExecutionStateIfPossible() {
        if (!executionFinished || pendingAsyncExecutions != 0 || executionStateCleared) {
            return
        }
        executionStateCleared = true

        this.action = null
        this.useCase = null
        this.task = null
        this.actionsRunner = null

        this.map?.clear()
        this.map = null

        this.outcomes?.clear()
        this.outcomes = null

        this.Frontend = null
        this.NaeModule = null
        this.Plugin = null
    }

    def initFieldsMap(Map<String, String> fieldIds) {
        fieldIds.each { name, id ->
            set(name, fieldFactory.buildFieldWithoutValidation(useCase, id, null))
        }
    }

    def initTransitionsMap(Map<String, String> transitionIds) {
        transitionIds.each { name, id ->
            set(name, useCase.petriNet.transitions[id])
        }
    }

    def copyBehavior(Field field, Transition transition, Case useCase = this.useCase) {
        if (!useCase.hasFieldBehavior(field.stringId, transition.stringId)) {
            useCase.dataSet.get(field.stringId).addBehavior(transition.stringId, transition.dataSet.get(field.stringId).behavior)
        }
    }

    def visible = { Field field, Transition trans, Case useCase = this.useCase ->
        copyBehavior(field, trans, useCase)
        useCase.dataSet.get(field.stringId).makeVisible(trans.stringId)
    }

    def editable = { Field field, Transition trans, Case useCase = this.useCase ->
        copyBehavior(field, trans, useCase)
        useCase.dataSet.get(field.stringId).makeEditable(trans.stringId)
    }

    def required = { Field field, Transition trans, Case useCase = this.useCase ->
        copyBehavior(field, trans, useCase)
        useCase.dataSet.get(field.stringId).makeRequired(trans.stringId)
    }

    def optional = { Field field, Transition trans, Case useCase = this.useCase ->
        copyBehavior(field, trans, useCase)
        useCase.dataSet.get(field.stringId).makeOptional(trans.stringId)
    }

    def hidden = { Field field, Transition trans, Case useCase = this.useCase ->
        copyBehavior(field, trans, useCase)
        useCase.dataSet.get(field.stringId).makeHidden(trans.stringId)
    }

    def forbidden = { Field field, Transition trans, Case useCase = this.useCase ->
        copyBehavior(field, trans, useCase)
        useCase.dataSet.get(field.stringId).makeForbidden(trans.stringId)
    }

    def initial = { Field field, Transition trans, Case useCase = this.useCase ->
        useCase.petriNet.transitions.get(trans.stringId).dataSet.get(field.stringId).behavior
    }

    def unchanged = { return UNCHANGED_VALUE }

    def initValueOfField = { Field field, Map<String, String> params = [:] ->
        if (!field.hasDefault()) {
            return null
        } else if (field.isDynamicDefaultValue()) {
            return initValueExpressionEvaluator.evaluate(useCase, field, params)
        }
        return field.defaultValue
    }

    def transitions = { return TRANSITIONS }

    def getInit() {
        return initValueOfField
    }

    def init(Field field) {
        return initValueOfField(field)
    }

    /**
     * Changes behavior of a given field on given transition (transitions) or on each transition containing a field if certain condition is being met.
     * <br>
     * Example 1:
     * <pre>
     *     condition: f.conditionId,
     *     text: f.textId,
     *     transition: t.transitionId;
     *
     *     make text, visible on transition when { condition.value == true }
     * </pre>
     * This code will change the field <i>text</i> behaviour to <i>visible</i> on given transition when field's <i>condition</i> value is equal to <i>true</i>.
     *
     * Example 2:
     * <pre>
     *     condition: f.conditionId,
     *     text: f.textId,
     *     transition: t.transitionId,
     *     anotherTransition: t.anotherTransitionId;
     *
     *     make text, visible on ([transition, anotherTransition]) when { condition.value == true }
     * </pre>
     * This code will change the field <i>text</i> behaviour to <i>visible</i> on given transitions when field's <i>condition</i> value is equal to <i>true</i>.
     *
     * Example 3:
     * <pre>
     *     condition: f.conditionId,
     *     text: f.textId;
     *
     *     make text, visible on transitions when { condition.value == true }
     * </pre>
     *
     * This code will change the field <i>text</i> behaviour to <i>visible</i> on each transition that contains the field <i>text</i> when field's <i>condition</i> value is equal to <i>true</i>.
     * @param field which behaviour will be changed
     * @param behavior one of initial, visible, editable, required, optional, hidden, forbidden
     */
    def make(Field field, Closure behavior) {
        def behaviorClosureResult

        [on: { Object transitionObject ->
            [when: { Closure condition ->
                if (condition()) {
                    if (transitionObject instanceof Transition) {
                        behaviorClosureResult = behavior(field, transitionObject)
                        saveFieldBehavior(field, transitionObject, (behavior == initial) ? behaviorClosureResult as Set : null)
                    } else if (transitionObject instanceof List<?>) {
                        transitionObject.each { trans ->
                            if (trans instanceof Transition) {
                                if (trans.dataSet.containsKey(field.stringId)) {
                                    behaviorClosureResult = behavior(field, trans)
                                    saveFieldBehavior(field, trans, (behavior == initial) ? behaviorClosureResult as Set : null)
                                }
                            } else if (trans instanceof Task) {
                                saveFieldBehaviorWithTask(field, trans, behavior, behaviorClosureResult)
                            } else {
                                throw new IllegalArgumentException("Invalid call of make method. Method call should contain a list of transitions.")
                            }
                        }
                    } else if (transitionObject instanceof Closure) {
                        if (transitionObject == transitions) {
                            useCase.petriNet.transitions.each { transitionEntry ->
                                Transition trans = transitionEntry.value
                                if (trans.dataSet.containsKey(field.stringId)) {
                                    behaviorClosureResult = behavior(field, trans)
                                    saveFieldBehavior(field, trans, (behavior == initial) ? behaviorClosureResult as Set : null)
                                }
                            }
                        } else {
                            throw new IllegalArgumentException("Invalid call of make method. Method call should contain specific transition (transitions) or keyword \'transitions\'.")
                        }
                    } else if (transitionObject instanceof Task) {
                        saveFieldBehaviorWithTask(field, transitionObject, behavior, behaviorClosureResult)
                    } else {
                        throw new IllegalArgumentException("Invalid call of make method. Method call should contain specific transition (transitions) or keyword \'transitions\'.")
                    }
                }
            }]
        }]
    }

    /**
     * Changes behavior of given fields on given transition (transitions) or on each transition containing given fields if certain condition is being met.
     * <br>
     * Example 1:
     * <pre>
     *     condition: f.conditionId,
     *     text: f.textId,
     *     anotherText: f.anotherTextId,
     *     transition: t.transitionId;
     *
     *     make [text, anotherText], visible on transition when { condition.value == true }
     * </pre>
     * This code will change the behavior of fields <i>text</i> and <i>anotherText</i> to <i>visible</i> on given transition when field's <i>condition</i> value is equal to <i>true</i>.
     *
     * Example 2:
     * <pre>
     *     condition: f.conditionId,
     *     text: f.textId,
     *     anotherText: f.anotherTextId,
     *     transition: t.transitionId,
     *     anotherTransition: t.anotherTransitionId;
     *
     *     make [text, anotherText], visible on ([transition, anotherTransition]) when { condition.value == true }
     * </pre>
     * This code will change the behavior of fields <i>text</i> and <i>anotherText</i> to <i>visible</i> on given transition when field's <i>condition</i> value is equal to <i>true</i>.
     *
     * Example 3:
     * <pre>
     *     condition: f.conditionId,
     *     text: f.textId,
     *     anotherText: f.anotherTextId;
     *
     *     make [text, anotherText], visible on transitions when { condition.value == true }
     * </pre>
     *
     * Example 4:
     * <pre>
     *     taskRef: f.taskRef_0;
     *     def taskIds = [taskRef.value[0]] as List
     *     make ["referenced_text"], editable on taskIds when { true }
     * </pre>
     *
     * Example 5:
     * <pre>
     *     taskRef: f.taskRef_0;
     *     def tasks = [taskService.findOne(taskRef_0.value[0])] as List
     *     def field = getFieldOfTask(tasks[0].stringId, "referenced_text")
     *     make [field], editable on tasks when { true }
     * </pre>
     * @param list of fields which behaviour will be changed
     * @param behavior one of initial, visible, editable, required, optional, hidden, forbidden
     */
    def make(List<?> fields, Closure behavior) {
        def behaviorClosureResult

        [on: { Object transitionObject ->
            [when: { Closure condition ->
                if (condition()) {
                    if (transitionObject instanceof Transition) {
                        fields.forEach { field ->
                            behaviorClosureResult = behavior(field, transitionObject)
                            saveFieldBehavior(field as Field, transitionObject, (behavior == initial) ? behaviorClosureResult as Set : null)
                        }
                    } else if (transitionObject instanceof List<?>) {
                        transitionObject.each { trans ->
                            if (trans instanceof Transition) {
                                fields.each { field ->
                                    if (trans.dataSet.containsKey(field.stringId)) {
                                        behaviorClosureResult = behavior(field, trans)
                                        saveFieldBehavior(field as Field, trans, (behavior == initial) ? behaviorClosureResult as Set : null)
                                    }
                                }
                            } else if (trans instanceof Task) {
                                fields.forEach { field ->
                                    saveFieldBehaviorWithTask(field as Field<?>, trans, behavior, behaviorClosureResult)
                                }
                            } else if (trans instanceof String) {
                                fields.each { fieldId ->
                                    if (fieldId instanceof String) {
                                        Task task = findTask(trans as String)
                                        Field<?> field = getFieldOfTask(trans as String, fieldId as String)
                                        saveFieldBehaviorWithTask(field, task, behavior, behaviorClosureResult)
                                    } else {
                                        throw new IllegalArgumentException("Invalid call of make method. If 'on' attribute represents list of task IDs, then field attribute should represent field IDs.")
                                    }
                                }
                            } else {
                                throw new IllegalArgumentException("Invalid call of make method. Method call should contain a list of transitions.")
                            }
                        }
                    } else if (transitionObject instanceof Closure) {
                        if (transitionObject == transitions) {
                            useCase.petriNet.transitions.each { transitionEntry ->
                                Transition trans = transitionEntry.value
                                fields.each { field ->
                                    if (trans.dataSet.containsKey(field.stringId)) {
                                        behaviorClosureResult = behavior(field, trans)
                                        saveFieldBehavior(field as Field, trans, (behavior == initial) ? behaviorClosureResult as Set : null)
                                    }
                                }
                            }
                        } else {
                            throw new IllegalArgumentException("Invalid call of make method. Method call should contain specific transition (transitions) or keyword \'transitions\'.")
                        }
                    } else if (transitionObject instanceof Task) {
                        fields.forEach { field ->
                            saveFieldBehaviorWithTask(field, transitionObject, behavior, behaviorClosureResult)
                        }
                    } else {
                        throw new IllegalArgumentException("Invalid call of make method. Method call should contain specific transition (transitions) or keyword \'transitions\'.")
                    }
                }
            }]
        }]
    }

    protected void saveFieldBehaviorWithTask(Field<?> field, Task task, Closure behavior, def behaviorClosureResult) {
        Case aCase = workflowService.findOne(task.caseId)
        Transition transition = aCase.getPetriNet().getTransition(task.getTransitionId())
        behaviorClosureResult = behavior(field, transition, aCase)
        saveFieldBehavior(field, transition, (behavior == initial) ? behaviorClosureResult as Set : null, aCase, Optional.of(task))
    }

    protected SetDataEventOutcome createSetDataEventOutcome(Case useCase = this.useCase, Optional<Task> task = this.task) {
        return new SetDataEventOutcome(useCase, task.orElse(null))
    }

    def saveFieldBehavior(Field field, Transition trans, Set<FieldBehavior> initialBehavior, Case targetCase = this.useCase, Optional<Task> targetTask = this.task) {
        Map<String, Set<FieldBehavior>> fieldBehavior = targetCase.dataSet.get(field.stringId).behavior
        if (initialBehavior != null)
            fieldBehavior.put(trans.stringId, initialBehavior)
        saveTargetCase(targetCase)
        ChangedField changedField = new ChangedField(field.stringId)
        changedField.addAttribute("type", field.type.name)
        changedField.addBehavior(fieldBehavior)
        SetDataEventOutcome outcome = createSetDataEventOutcome(targetCase, targetTask)
        outcome.addChangedField(field.stringId, changedField)
        this.outcomes.add(outcome)
    }

    def saveChangedChoices(ChoiceField field, Case targetCase = this.useCase, Optional<Task> targetTask = this.task) {
        targetCase.dataSet.get(field.stringId).choices = field.choices
        saveTargetCase(targetCase)
        ChangedField changedField = new ChangedField(field.stringId)
        changedField.addAttribute("choices", field.choices.collect { it.getTranslation(LocaleContextHolder.locale) })
        SetDataEventOutcome outcome = createSetDataEventOutcome(targetCase, targetTask)
        outcome.addChangedField(field.stringId, changedField)
        this.outcomes.add(outcome)
    }

    def saveChangedAllowedNets(CaseField field, Case targetCase = this.useCase, Optional<Task> targetTask = this.task) {
        targetCase.dataSet.get(field.stringId).allowedNets = field.allowedNets
        saveTargetCase(targetCase)
        ChangedField changedField = new ChangedField(field.stringId)
        changedField.addAttribute("allowedNets", field.allowedNets)
        SetDataEventOutcome outcome = createSetDataEventOutcome(targetCase, targetTask)
        outcome.addChangedField(field.stringId, changedField)
        this.outcomes.add(outcome)
    }

    def saveChangedOptions(MapOptionsField field, Case targetCase = this.useCase, Optional<Task> targetTask = this.task) {
        targetCase.dataSet.get(field.stringId).options = field.options
        saveTargetCase(targetCase)
        ChangedField changedField = new ChangedField(field.stringId)
        changedField.addAttribute("options", field.options.collectEntries { key, value -> [key, (value as I18nString).getTranslation(LocaleContextHolder.locale)] })
        SetDataEventOutcome outcome = createSetDataEventOutcome(targetCase, targetTask)
        outcome.addChangedField(field.stringId, changedField)
        this.outcomes.add(outcome)
    }

    def saveChangedValidation(Field field, Case targetCase = this.useCase, Optional<Task> targetTask = this.task) {
        targetCase.dataSet.get(field.stringId).validations = field.validations
        saveTargetCase(targetCase)
        List<Validation> compiled = field.validations.collect { it.clone() }
        compiled.findAll { it instanceof DynamicValidation }.collect { (DynamicValidation) it }.each {
            it.compiledRule = dataValidationExpressionEvaluator.compile(targetCase, it.expression)
        }
        ChangedField changedField = new ChangedField(field.stringId)
        changedField.addAttribute("validations", compiled.collect { it.getLocalizedValidation(LocaleContextHolder.locale) })
        SetDataEventOutcome outcome = createSetDataEventOutcome(targetCase, targetTask)
        outcome.addChangedField(field.stringId, changedField)
        this.outcomes.add(outcome)
    }

    def close = { Transition[] transitions ->
        ITaskService service = (ITaskService) ApplicationContextProvider.getBean("taskService")
        if (!service) {
            log.error("Could not find task service")
            return
        }

        def transitionIds = transitions.collect { it.stringId } as Set
        service.cancelTasksWithoutReload(transitionIds, useCase.stringId)
    }

    def execute(String taskId) {
        [with : { Map dataSet ->
            executeTasks(dataSet, taskId, { it._id.isNotNull() })
        },
         where: { Closure<Predicate> closure ->
             [with: { Map dataSet ->
                 executeTasks(dataSet, taskId, closure)
             }]
         }]
    }

    def execute(Task task) {
        [with : { Map dataSet ->
            executeTasks(dataSet, task.stringId, { it._id.isNotNull() })
        },
         where: { Closure<Predicate> closure ->
             [with: { Map dataSet ->
                 executeTasks(dataSet, task.stringId, closure)
             }]
         }]
    }

    void executeTasks(Map dataSet, String taskId, Closure<Predicate> predicateClosure) {
        List<String> caseIds = searchCases(predicateClosure)
        QTask qTask = new QTask("task")
        Page<Task> tasksPage = taskService.searchAll(qTask.transitionId.eq(taskId).and(qTask.caseId.in(caseIds)))
        tasksPage?.content?.each { task ->
            addTaskOutcomes(task, dataSet)
        }
    }

    void executeTask(String transitionId, Map dataSet) {
        QTask qTask = new QTask("task")
        Task task = taskService.searchOne(qTask.transitionId.eq(transitionId).and(qTask.caseId.eq(useCase.stringId)))
        addTaskOutcomes(task, dataSet)
    }

    private addTaskOutcomes(Task task, Map dataSet) {
        AssignTaskEventOutcome assignOutcome = taskService.assignTask(new TaskParams(task.stringId))
        this.outcomes.add(assignOutcome)
        SetDataEventOutcome setDataOutcome = dataService.setData(assignOutcome.getTask(), ImportHelper.populateDataset(dataSet as Map<String, Map<String, String>>))
        this.outcomes.add(setDataOutcome)
        FinishTaskEventOutcome finishOutcome = taskService.finishTask(new TaskParams(setDataOutcome.getTask()))
        this.outcomes.add(finishOutcome)
    }

    List<String> searchCases(Closure<Predicate> predicates) {
        QCase qCase = new QCase("case")
        def expression = predicates(qCase)
        Page<Case> page = workflowService.searchAll(expression)

        return page.content.collect { it.stringId }
    }

    def change(String fieldId, String caseId, String taskId = null) {
        Case targetCase
        if (caseId == null) {
            throw new IllegalArgumentException("Case ID cannot be null when setting data between processes.")
        }
        targetCase = workflowService.findOne(caseId)
        Task targetTask = null
        if (taskId != null) {
            targetTask = taskService.findOne(taskId)
        }
        Field field = targetCase.getPetriNet().getDataSet().get(fieldId)
        change(field, targetCase, Optional.of(targetTask))
    }

    def change(Field field, Case targetCase = this.useCase, Optional<Task> targetTask = this.task) {
        [about              : { cl -> // TODO: deprecated
            changeFieldValue(field, cl, targetCase, targetTask)
        },
         value              : { cl ->
             changeFieldValue(field, cl, targetCase, targetTask)
         },
         choices            : { cl ->
             if (!(field instanceof MultichoiceField || field instanceof EnumerationField))
                 return

             def values = cl()
             if (values == null || (values instanceof Closure && values() == UNCHANGED_VALUE))
                 return


             if (!(values instanceof Collection))
                 values = [values]
             field = (ChoiceField) field
             if (values.every { it instanceof I18nString }) {
                 field.setChoices(values as Set<I18nString>)
             } else {
                 field.setChoicesFromStrings(values as Set<String>)
             }
             saveChangedChoices(field, targetCase, targetTask)
         },
         allowedNets        : { cl ->
             if (!(field instanceof CaseField)) // TODO make this work with FilterField as well
                 return

             def allowedNets = cl()
             if (allowedNets instanceof Closure && allowedNets() == UNCHANGED_VALUE)
                 return

             field = (CaseField) field
             if (allowedNets == null) {
                 field.setAllowedNets(new ArrayList<String>())
             } else if (allowedNets instanceof List) {
                 field.setAllowedNets(allowedNets)
             } else {
                 return
             }
             saveChangedAllowedNets(field, targetCase, targetTask)
         },
         options            : { cl ->
             if (!(field instanceof MultichoiceMapField || field instanceof EnumerationMapField
                     || field instanceof MultichoiceField || field instanceof EnumerationField))
                 return

             def options = cl()
             if (options == null || (options instanceof Closure && options() == UNCHANGED_VALUE))
                 return
             if (!(options instanceof Map && options.every { it.getKey() instanceof String }))
                 return

             if (field instanceof MapOptionsField) {
                 field = (MapOptionsField) field
                 if (options.every { it.getValue() instanceof I18nString }) {
                     field.setOptions(options)
                 } else {
                     Map<String, I18nString> newOptions = new LinkedHashMap<>()
                     options.each { it -> newOptions.put(it.getKey() as String, new I18nString(it.getValue() as String)) }
                     field.setOptions(newOptions)
                 }
                 saveChangedOptions(field, targetCase, targetTask)
             } else if (field instanceof ChoiceField) {
                 field = (ChoiceField) field
                 if (options.every { it.getValue() instanceof I18nString }) {
                     Set<I18nString> choices = new LinkedHashSet<>()
                     options.forEach({ k, v -> choices.add(v) })
                     field.setChoices(choices)
                 } else {
                     Set<I18nString> newChoices = new LinkedHashSet<>()
                     options.each { it -> newChoices.add(new I18nString(it.getValue() as String)) }
                     field.setChoices(newChoices)
                 }
                 saveChangedChoices(field, targetCase, targetTask)
             }

         },
         validations        : { cl ->
             changeFieldValidations(field, cl, targetCase, targetTask)
         },
         componentProperties: { cl ->
             def properties = cl()
             if (properties == null || (properties instanceof Closure && properties() == UNCHANGED_VALUE)) {
                 return
             }
             if (!(properties instanceof Map && properties.every { it.getKey() instanceof String })) {
                 return
             }

             addSetDataOutcomeToOutcomes(dataService.changeComponentProperties(targetCase, targetTask.get(), field.stringId, properties))
         }
        ]
    }

    void changeFieldValue(Field field, def cl, Case targetCase = this.useCase, Optional<Task> targetTask = this.task) {
        def value = cl()
        if (value instanceof Closure) {
            if (value == initValueOfField) {
                value = initValueOfField(field)

            } else if (value() == UNCHANGED_VALUE) {
                return
            }
        }
        if (value == null && targetCase.dataSet.get(field.stringId).value != null) {
            if (field instanceof FileListField && targetTask.isPresent()) {
                field.value.namesPaths.forEach(namePath -> {
                    dataService.deleteFileByName(targetTask.get().stringId, field.stringId, namePath.name)
                })
            }
            if (field instanceof FileField && targetTask.isPresent()) {
                dataService.deleteFile(targetTask.get().stringId, field.stringId)
            }
            field.clearValue()
            saveChangedValue(field, targetCase)
        }
        if (value != null) {
            if (field instanceof CaseField) {
                value = ((List) value).stream().map({ entry -> entry instanceof Case ? entry.getStringId() : entry }).collect(Collectors.toList())
                dataService.validateCaseRefValue((List<String>) value, ((CaseField) field).getAllowedNets())
            }
            if (field instanceof NumberField) {
                value = value as Double
            }
            if (field instanceof ActorListField && (value instanceof String[] || value instanceof List)) {
                LinkedHashSet<ActorFieldValue> actorFieldValues = new LinkedHashSet<>()
                value.each { id ->
                    AbstractUser user = userService.findById(id as String, null)
                    if (user != null) {
                        actorFieldValues.add(new UserFieldValue(user))
                    } else {
                        Group group = groupService.findById((String) id)
                        actorFieldValues.add(new GroupFieldValue(group))
                    }
                }
                value = new ActorListFieldValue(actorFieldValues)
            }
            if (field instanceof ActorField && value instanceof String) {
                AbstractUser user = userService.findById(value, null)
                if (user != null) {
                    value = new UserFieldValue(user)
                } else {
                    Group group = groupService.findById(value)
                    value = new GroupFieldValue(group)
                }
            }
//            if (field instanceof TaskField && targetTask.isPresent()) {
//                dataService.validateTaskRefValue(value, targetTask.get().getStringId());
//            }
            field.value = value
            saveChangedValue(field, targetCase)
        }

        targetCase = dataService.applyFieldConnectedChanges(targetCase, field)
        ChangedField changedField = new ChangedField(field.stringId)
        if (field instanceof I18nField) {
            changedField.attributes.put("value", value)
        } else {
            changedField.addAttribute("value", value)
        }
        changedField.addAttribute("type", field.type.name)
        SetDataEventOutcome outcome = createSetDataEventOutcome(targetCase, targetTask)
        outcome.addChangedField(field.stringId, changedField)
        this.outcomes.add(outcome)
    }

    def saveTargetCase(Case targetCase) {
        if (targetCase != useCase) {
            workflowService.save(targetCase)
        }
    }

    def saveChangedValue(Field field, Case targetCase = useCase) {
        targetCase.dataSet.get(field.stringId).value = field.value
        saveTargetCase(targetCase)
    }

    void changeFieldValidations(Field field, def cl, Case targetCase = this.useCase, Optional<Task> targetTask = this.task) {
        def valid = cl()
        if (valid == UNCHANGED_VALUE)
            return
        List<Validation> newValidations = []
        if (valid != null) {
            if (valid instanceof String) {
                newValidations = [new Validation(valid as String)]
            } else if (valid instanceof Validation) {
                newValidations = [valid]
            } else if (valid instanceof Collection) {
                if (valid.every { it instanceof Validation }) {
                    newValidations = valid
                } else {
                    newValidations = valid.collect { new Validation(it as String) }
                }
            }
        }
        field.validations = newValidations
        saveChangedValidation(field, targetCase, targetTask)
    }

    def always = { return ALWAYS_GENERATE }
    def once = { return ONCE_GENERATE }

    def generate(String methods, Closure repeated) {
        [into: { Field field ->
            if (field.type == FieldType.FILE)
                File f = new FileGenerateReflection(useCase, field as FileField, repeated() == ALWAYS_GENERATE).callMethod(methods) as File
            else if (field.type == FieldType.TEXT)
                new TextGenerateReflection(useCase, field as TextField, repeated() == ALWAYS_GENERATE).callMethod(methods) as String
            /*if(f != null) {
                useCase.dataSet.get(field.objectId).value = f.name
                field.value = f.name
            }*/
        }]
    }

    def changeCaseProperty(String property) {
        [about: { cl ->
            def value = cl()
            if (value instanceof Closure && value() == UNCHANGED_VALUE) return
            useCase."$property" = value

            if (property == "title" || property == "color") {
                List<Task> tasks = taskService.findAllByCase(useCase.stringId)

                tasks.each { task ->
                    task."case${property.capitalize()}" = value
                }
                taskService.save(tasks)
            }

            outcomes.add(new ChangeCasePropertyOutcome(useCase))
        }]
    }

    //Cache manipulation
    def cache(String name, Object value) {
        actionsRunner.addToCache("${useCase.stringId}-${name}", value)
    }

    def cache(String name) {
        return actionsRunner.getFromCache("${useCase.stringId}-${name}" as String)
    }

    def cacheFree(String name) {
        actionsRunner.removeFromCache("${useCase.stringId}-${name}")
    }

    //Get PSC - DSL only for Insurance
    def byCode = { String code ->
        return actionsRunner.postalCodeService.findAllByCode(code)
    }

    def byCity = { String city ->
        return actionsRunner.postalCodeService.findAllByCity(city)
    }

    def psc(Closure find, String input) {
        if (find)
            return find(input)
        return null
    }

    @Deprecated(since = "7.0.0")
    def byIco = { String ico ->
        return actionsRunner.orsrService.findByIco(ico)
    }

    def orsr(Closure find, String ico) {
        return find?.call(ico)
    }

    <T> Nullable<T> nullable(T value) {
        return Nullable.of(value)
    }

    Object get(String key) { map[key] }

    void set(String key, Object value) { map[key] = value }

    List<Case> findCases(Closure<Predicate> predicate) {
        QCase qCase = new QCase("case")
        Page<Case> result = workflowService.searchAll(predicate(qCase))
        return result.content
    }

    List<Case> findCases(Closure<Predicate> predicate, Pageable pageable) {
        QCase qCase = new QCase("case")
        Page<Case> result = workflowService.search(predicate(qCase), pageable)
        return result.content
    }

    Case findCase(Closure<Predicate> predicate) {
        QCase qCase = new QCase("case")
        return workflowService.searchOne(predicate(qCase))
    }

    Case findCase(String stringId) {
        return workflowService.findOne(stringId)
    }

    Case createCase(String identifier, String title = null, String color = "", AbstractUser author = userService.loggedOrSystem,
                    Locale locale = LocaleContextHolder.getLocale(), Map<String, String> params = [:]) {
        CreateCaseEventOutcome outcome = workflowService.createCase(CreateCaseParams.with()
                .processIdentifier(identifier)
                .title(title)
                .color(color)
                .author(ActorTransformer.toLoggedUser(author))
                .locale(locale)
                .params(params)
                .build())
        this.outcomes.add(outcome)
        return outcome.getCase()
    }

    Case createCase(PetriNet net, String title = net.defaultCaseName.getTranslation(locale), String color = "",
                    AbstractUser author = userService.loggedOrSystem, Locale locale = LocaleContextHolder.getLocale(), Map<String, String> params = [:]) {
        CreateCaseEventOutcome outcome = workflowService.createCase(CreateCaseParams.with()
                .process(net)
                .title(title)
                .color(color)
                .author(ActorTransformer.toLoggedUser(author))
                .locale(locale)
                .params(params)
                .build())
        this.outcomes.add(outcome)
        return outcome.getCase()
    }

    Case deleteCase(Case useCase) {
        DeleteCaseEventOutcome outcome = workflowService.deleteCase(new DeleteCaseParams(useCase))
        this.outcomes.add(outcome)
        return outcome.case
    }

    Case deleteCase(String caseId) {
        DeleteCaseEventOutcome outcome = workflowService.deleteCase(new DeleteCaseParams(caseId))
        this.outcomes.add(outcome)
        return outcome.case
    }

    boolean scheduleExecution(String taskId, Object when) {
        LocalDateTime startDate = null
        try {
            startDate = FieldFactory.parseDateTime(when)
        } catch (RuntimeException ignored) {
        }
        if (startDate == null) {
            log.warn("Task [{}] was not scheduled, value [{}] cannot be converted to date time", taskId, when)
            return false
        }
        Optional<Task> taskToSchedule = taskService.findOptionalById(taskId)
        if (taskToSchedule.isEmpty()) {
            log.warn("Task [{}] was not scheduled, it is not local or does not exist", taskId)
            return false
        }
        return timeTriggerSchedulingService.reschedule(taskToSchedule.get(), startDate)
    }

    Task assignTask(String transitionId, Case aCase = useCase, AbstractUser user = userService.loggedOrSystem, Map<String, String> params = [:]) {
        String taskId = getTaskId(transitionId, aCase)
        AssignTaskEventOutcome outcome = taskService.assignTask(TaskParams.with()
                .taskId(taskId)
                .user(user)
                .params(params)
                .build())
        this.outcomes.add(outcome)
        return outcome.getTask()
    }

    Task assignTask(Task task, AbstractUser user = userService.loggedOrSystem, Map<String, String> params = [:]) {
        return addTaskOutcomeAndReturnTask(taskService.assignTask(TaskParams.with()
                .task(task)
                .user(user)
                .params(params)
                .build()))
    }

    void assignTasks(List<Task> tasks, AbstractUser assignee = userService.loggedOrSystem, Map<String, String> params = [:]) {
        this.outcomes.addAll(taskService.assignTasks(tasks, assignee, params))
    }

    Task cancelTask(String transitionId, Case aCase = useCase, AbstractUser user = userService.loggedOrSystem, Map<String, String> params = [:]) {
        String taskId = getTaskId(transitionId, aCase)
        return addTaskOutcomeAndReturnTask(taskService.cancelTask(TaskParams.with()
                .taskId(taskId)
                .user(user)
                .params(params)
                .build()))
    }

    Task cancelTask(Task task, AbstractUser user = userService.loggedOrSystem, Map<String, String> params = [:]) {
        return addTaskOutcomeAndReturnTask(taskService.cancelTask(TaskParams.with()
                .task(task)
                .user(user)
                .params(params)
                .build()))
    }

    void cancelTasks(List<Task> tasks, AbstractUser user = userService.loggedOrSystem, Map<String, String> params = [:]) {
        this.outcomes.addAll(taskService.cancelTasks(tasks, user, params))
    }

    private Task addTaskOutcomeAndReturnTask(TaskEventOutcome outcome) {
        this.outcomes.add(outcome)
        return outcome.getTask()
    }

    void finishTask(String transitionId, Case aCase = useCase, AbstractUser user = userService.loggedOrSystem, Map<String, String> params = [:]) {
        String taskId = getTaskId(transitionId, aCase)
        addTaskOutcomeAndReturnTask(taskService.finishTask(TaskParams.with()
                .taskId(taskId)
                .user(user)
                .params(params)
                .build()))
    }

    void finishTask(Task task, AbstractUser user = userService.loggedOrSystem, Map<String, String> params = [:]) {
        addTaskOutcomeAndReturnTask(taskService.finishTask(TaskParams.with()
                .task(task)
                .user(user)
                .params(params)
                .build()))
    }

    void finishTasks(List<Task> tasks, AbstractUser finisher = userService.loggedOrSystem, Map<String, String> params = [:]) {
        this.outcomes.addAll(taskService.finishTasks(tasks, finisher, params))
    }

    List<Task> findTasks(Closure<Predicate> predicate) {
        QTask qTask = new QTask("task")
        Page<Task> result = taskService.searchAll(predicate(qTask))
        return result.content
    }

    List<Task> findTasks(Closure<Predicate> predicate, Pageable pageable) {
        QTask qTask = new QTask("task")
        Page<Task> result = taskService.search(predicate(qTask), pageable)
        return result.content
    }

    Task findTask(Closure<Predicate> predicate) {
        QTask qTask = new QTask("task")
        return taskService.searchOne(predicate(qTask))
    }

    Task findTask(String mongoId) {
        return taskService.findById(mongoId)
    }

    String getTaskId(String transitionId, Case aCase = useCase) {
        List<TaskReference> refs = taskService.findAllByCase(aCase.stringId, null)
        refs.find { it.transitionId == transitionId }.stringId
    }

    @Authorize(authority = ["ADMIN"])
    @Authorize(authority = ["ROLE_ASSIGN_TO_USER"])
    AbstractUser assignRole(String roleMongoId, AbstractUser user = userService.loggedUser) {
        AbstractUser actualUser = userService.addRole(user, roleMongoId)
        return actualUser
    }

    @Authorize(authority = ["ADMIN"])
    @Authorize(authority = ["ROLE_ASSIGN_TO_USER"])
    AbstractUser assignRole(String roleId, String netId, AbstractUser user = userService.loggedUser, Pageable pageable = Pageable.unpaged()) {
        List<PetriNet> nets = petriNetService.getByIdentifier(netId, pageable).content
        nets.forEach({ net -> user = assignRole(roleId, net, user) })
        return user
    }

    @Authorize(authority = ["ADMIN"])
    @Authorize(authority = ["ROLE_ASSIGN_TO_USER"])
    AbstractUser assignRole(String roleId, PetriNet net, AbstractUser user = userService.loggedUser) {
        AbstractUser actualUser = userService.addRole(user, net.roles.values().find { role -> role.importId == roleId }.stringId)
        return actualUser
    }

    @Authorize(authority = ["ADMIN"])
    @Authorize(authority = ["ROLE_ASSIGN_TO_USER"])
    AbstractUser assignRole(String roleId, String netId, Version version, AbstractUser user = userService.loggedUser) {
        PetriNet net = petriNetService.getPetriNet(netId, version)
        return assignRole(roleId, net, user)
    }

    @Authorize(authority = ["ADMIN"])
    @Authorize(authority = ["ROLE_ASSIGN_TO_USER"])
    AbstractUser removeRole(String roleMongoId, AbstractUser user = userService.loggedUser) {
        AbstractUser actualUser = userService.removeRole(user, roleMongoId)
        return actualUser
    }

    @Authorize(authority = ["ADMIN"])
    @Authorize(authority = ["ROLE_ASSIGN_TO_USER"])
    AbstractUser removeRole(String roleId, String netId, AbstractUser user = userService.loggedUser, Pageable pageable = Pageable.unpaged()) {
        List<PetriNet> nets = petriNetService.getByIdentifier(netId, pageable).content
        nets.forEach({ net -> user = removeRole(roleId, net, user) })
        return user
    }

    @Authorize(authority = ["ADMIN"])
    @Authorize(authority = ["ROLE_ASSIGN_TO_USER"])
    AbstractUser removeRole(String roleId, PetriNet net, AbstractUser user = userService.loggedUser) {
        AbstractUser actualUser = userService.removeRole(user, net.roles.values().find { role -> role.importId == roleId }.stringId)
        return actualUser
    }

    @Authorize(authority = ["ADMIN"])
    @Authorize(authority = ["ROLE_ASSIGN_TO_USER"])
    AbstractUser removeRole(String roleId, String netId, Version version, AbstractUser user = userService.loggedUser) {
        PetriNet net = petriNetService.getPetriNet(netId, version)
        return removeRole(roleId, net, user)
    }

    SetDataEventOutcome setData(Task task, Map dataSet, Map<String, String> params = [:]) {
        return setData(task.stringId, dataSet, params)
    }

    SetDataEventOutcome setData(String taskId, Map dataSet, Map<String, String> params = [:]) {
        return addSetDataOutcomeToOutcomes(dataService.setData(taskId, ImportHelper.populateDataset(dataSet), params))
    }

    SetDataEventOutcome setData(Transition transition, Map dataSet, Map<String, String> params = [:]) {
        return addSetDataOutcomeToOutcomes(setData(transition.importId, this.useCase, dataSet, params))
    }

    SetDataEventOutcome setData(String transitionId, Case useCase, Map dataSet, Map<String, String> params = [:]) {
        def taskId = useCase.tasks.find { it.transition == transitionId }?.task
        return addSetDataOutcomeToOutcomes(dataService.setData(taskId, ImportHelper.populateDataset(dataSet), params))
    }

    // todo: remove all deprecated
    @Deprecated
    SetDataEventOutcome setDataWithPropagation(String transitionId, Case caze, Map dataSet) {
        Task task = taskService.findOne(caze.tasks.find { it.transition == transitionId }.task)
        return setDataWithPropagation(task, dataSet)
    }

    @Deprecated
    SetDataEventOutcome setDataWithPropagation(Task task, Map dataSet) {
        return setDataWithPropagation(task.stringId, dataSet)
    }

    @Deprecated
    SetDataEventOutcome setDataWithPropagation(String taskId, Map dataSet) {
        Task task = taskService.findOne(taskId)
        return setData(task, dataSet)
    }

    private SetDataEventOutcome addSetDataOutcomeToOutcomes(SetDataEventOutcome outcome) {
        this.outcomes.add(outcome)
        return outcome
    }

    @Deprecated(since = "7.0.0")
    Map<String, ChangedField> makeDataSetIntoChangedFields(Map<String, Map<String, String>> map, Case caze, Task task) {
        return map.collect { fieldAttributes ->
            ChangedField changedField = new ChangedField(fieldAttributes.key)
            changedField.wasChangedOn(task)
            fieldAttributes.value.each { attribute ->
                changedField.addAttribute(attribute.key, attribute.value)
            }
            return changedField
        }.collectEntries {
            return [(it.id): (it)]
        }
    }

    Map<String, Field> getData(Task task, Map<String, String> params = [:]) {
        def useCase = workflowService.findOne(task.caseId)
        return mapData(addGetDataOutcomeToOutcomesAndReturnData(dataService.getData(task, useCase, params)))
    }

    Map<String, Field> getData(String taskId, Map<String, String> params = [:]) {
        Task task = taskService.findById(taskId)
        return getData(task, params)
    }

    Map<String, Field> getData(Transition transition, Map<String, String> params = [:]) {
        return getData(transition.stringId, this.useCase, params)
    }

    Map<String, Field> getData(String transitionId, Case useCase, Map<String, String> params = [:]) {
        def taskId = useCase.tasks.find { it.transition == transitionId }.task
        if (!taskId)
            return new HashMap<String, Field>()
        Task task = taskService.findById(taskId)
        return mapData(addGetDataOutcomeToOutcomesAndReturnData(dataService.getData(task, useCase, params)))
    }

    private List<Field> addGetDataOutcomeToOutcomesAndReturnData(GetDataEventOutcome outcome) {
        this.outcomes.add(outcome)
        return outcome.getData()
    }

    protected Map<String, Field> mapData(List<Field> data) {
        return data.collectEntries {
            [(it.importId): it]
        }
    }

    AbstractUser loggedUser() {
        return userService.loggedUser
    }

    void saveFileToField(Case targetCase, String targetTransitionId, String targetFieldId, String filename, String storagePath = null) {
        FileFieldValue fieldValue = new FileFieldValue()
        fieldValue.setName(filename)
        if (!storagePath) {
            storagePath = resolveStoragePath(targetCase, targetFieldId, filename)
        }
        fieldValue.setPath(storagePath)
        if (targetCase.stringId == useCase.stringId) {
            change targetCase.getField(targetFieldId) value { fieldValue }
        } else {
            String taskId = targetCase.getTasks().find(taskPair -> taskPair.transition == targetTransitionId).task
            def dataSet = [
                    targetFieldId: [
                            "value": filename + ":" + storagePath,
                            "type" : "file"
                    ]
            ]
            setData(taskId, dataSet)
        }
    }

    @NamedVariant
    void generatePdf(String sourceTransitionId, String targetFileFieldId,
                     Case sourceCase = useCase, Case targetCase = useCase, String targetTransitionId = null,
                     String template = null, List<String> excludedFields = [], Locale locale = null,
                     ZoneId dateZoneId = ZoneId.systemDefault(), Integer sideMargin = 75, Integer titleMargin = 0) {
        if (!sourceTransitionId || !targetFileFieldId)
            throw new IllegalArgumentException("Source transition or target file field is null")
        targetTransitionId = targetTransitionId ?: sourceTransitionId
        PdfResourceConfigurationProperties pdfResource = ApplicationContextProvider.getBean(PdfResourceConfigurationProperties.class) as PdfResourceConfigurationProperties
        String filename = pdfResource.getOutputDefaultName()
        String storagePath
        if (pdfResource.getOutputFolder()) {
            storagePath = pdfResource.getOutputFolder() + File.separator + targetCase.stringId + "-" + targetFileFieldId + "-" + filename
        } else {
            storagePath = resolveStoragePath(targetCase, targetFileFieldId, filename)
        }

        pdfResource.setOutputResource(new ClassPathResource(storagePath))
        if (template) {
            pdfResource.setTemplateResource(new FileSystemResource(template))
        }
        if (locale) {
            pdfResource.setTextLocale(locale)
        }
        pdfResource.setDateZoneId(dateZoneId)
        pdfResource.setMarginTitle(titleMargin)
        pdfResource.setMarginLeft(sideMargin)
        pdfResource.setMarginRight(sideMargin)
        pdfResource.updateProperties()
        pdfGenerator.setupPdfGenerator(pdfResource)
        pdfGenerator.generatePdf(sourceCase, sourceTransitionId, pdfResource, excludedFields)
        saveFileToField(targetCase, targetTransitionId, targetFileFieldId, filename, storagePath)
    }

    void generatePdf(Transition sourceTransition, FileField targetFileField, Case sourceCase = useCase, Case targetCase = useCase,
                     Transition targetTransition = null, String template = null, List<String> excludedFields = [], Locale locale = null,
                     ZoneId dateZoneId = ZoneId.systemDefault(), Integer sideMargin = 75, Integer titleMargin = 0) {
        if (!sourceTransition || !targetFileField)
            throw new IllegalArgumentException("Source transition or target file field is null")
        targetTransition = targetTransition ?: sourceTransition
        generatePdf(sourceTransition.stringId, targetFileField.importId, sourceCase, targetCase, targetTransition.stringId,
                template, excludedFields, locale, dateZoneId, sideMargin, titleMargin)
    }

    @NamedVariant
    void generatePDF(String sourceTransitionId, String targetFileFieldId,
                     Case sourceCase = useCase, Case targetCase = useCase, String targetTransitionId = null,
                     String template = null, List<String> excludedFields = [], Locale locale = null,
                     ZoneId dateZoneId = ZoneId.systemDefault(), Integer sideMargin = 75, Integer titleMargin = 20) {
        if (!sourceTransitionId || !targetFileFieldId)
            throw new IllegalArgumentException("Source transition or target file field is null")
        targetTransitionId = targetTransitionId ?: sourceTransitionId
        generatePdf(sourceTransitionId, targetFileFieldId, sourceCase, targetCase, targetTransitionId,
                template, excludedFields, locale, dateZoneId, sideMargin, titleMargin)
    }

    void generatePDF(Transition sourceTransition, FileField targetFileField, Case sourceCase = useCase, Case targetCase = useCase,
                     Transition targetTransition = null, String template = null, List<String> excludedFields = [], Locale locale = null,
                     ZoneId dateZoneId = ZoneId.systemDefault(), Integer sideMargin = 75, Integer titleMargin = 0) {
        if (!sourceTransition || !targetFileField)
            throw new IllegalArgumentException("Source transition or target file field is null")
        targetTransition = targetTransition ?: sourceTransition
        generatePdf(sourceTransition.stringId, targetFileField.importId, sourceCase, targetCase, targetTransition.stringId,
                template, excludedFields, locale, dateZoneId, sideMargin, titleMargin)
    }

    void generatePdf(String transitionId, FileField fileField, List<String> excludedFields = []) {
        generatePdf(sourceTransitionId: transitionId, targetFileFieldId: fileField, excludedFields: excludedFields)
    }

    void generatePdf(String transitionId, String fileFieldId, List<String> excludedFields, Case fromCase = useCase, Case saveToCase = useCase) {
        generatePdf(sourceTransitionId: transitionId, targetFileFieldId: fileFieldId, excludedFields: excludedFields, sourceCase: fromCase, targetCase: useCase)
    }

    void generatePdfWithTemplate(String transitionId, String fileFieldId, String template, Case fromCase = useCase, Case saveToCase = useCase) {
        generatePdf(sourceTransitionId: transitionId, targetFileFieldId: fileFieldId, template: template, sourceCase: fromCase, targetCase: saveToCase)
    }

    void generatePdfWithLocale(String transitionId, String fileFieldId, Locale locale, Case fromCase = useCase, Case saveToCase = useCase) {
        generatePdf(sourceTransitionId: transitionId, targetFileFieldId: fileFieldId, locale: locale, sourceCase: fromCase, targetCase: saveToCase)
    }

    void generatePdfWithZoneId(String transitionId, String fileFieldId, ZoneId dateZoneId = ZoneId.systemDefault(), Case fromCase = useCase, Case saveToCase = useCase) {
        generatePdf(sourceTransitionId: transitionId, targetFileFieldId: fileFieldId, dateZoneId: dateZoneId, sourceCase: fromCase, targetCase: saveToCase)
    }

    void sendEmail(List<String> to, String subject, String body) {
        MailDraft mailDraft = MailDraft.builder(mailProperties.getMailFrom(), to).subject(subject).body(body).build()
        sendMail(mailDraft)
    }

    void sendEmail(List<String> to, String subject, String body, Map<String, File> attachments) {
        MailDraft mailDraft = MailDraft.builder(mailProperties.getMailFrom(), to).subject(subject).body(body).attachments(attachments).build()
        sendMail(mailDraft)
    }

    void sendMail(MailDraft mailDraft) {
        mailService.sendMail(mailDraft)
    }

    def changeUserByEmail(String email) {
        [email  : { cl ->
            changeUserByEmail(email, "email", cl)
        },
         name   : { cl ->
             changeUserByEmail(email, "firstName", cl)
         },
         firstName   : { cl ->
             changeUserByEmail(email, "firstName", cl)
         },
         surname: { cl ->
             changeUserByEmail(email, "lastName", cl)
         },
         lastName   : { cl ->
             changeUserByEmail(email, "lastName", cl)
         },
         tel    : { cl ->
             changeUserByEmail(email, "tel", cl)
         },
        ]
    }

    def changeUser(String id) {
        [email  : { cl ->
            changeUser(id, "email", cl)
        },
         name   : { cl ->
             changeUser(id, "firstName", cl)
         },
         firstName   : { cl ->
             changeUser(id, "firstName", cl)
         },
         surname: { cl ->
             changeUser(id, "lastName", cl)
         },
         lastName   : { cl ->
             changeUser(id, "lastName", cl)
         },
         tel    : { cl ->
             changeUser(id, "tel", cl)
         },
        ]
    }

    def changeUser(AbstractUser user) {
        [email  : { cl ->
            changeUser(user, "email", cl)
        },
         name   : { cl ->
             changeUser(user, "firstName", cl)
         },
         firstName   : { cl ->
             changeUser(user, "firstName", cl)
         },
         surname: { cl ->
             changeUser(user, "lastName", cl)
         },
         lastName   : { cl ->
             changeUser(user, "lastName", cl)
         },
         tel    : { cl ->
             changeUser(user, "tel", cl)
         },
        ]
    }

    def changeUserByEmail(String email, String attribute, def cl) {
        Optional<AbstractUser> userOptional = userService.findUserByEmail(email, null)
        if (!userOptional.isPresent()) {
            log.error("Cannot find user with email [" + email + "]")
            return
        }
        AbstractUser user = userOptional.get()
        changeUser(user, attribute, cl)
    }

    def changeUser(String id, String attribute, def cl) {
        AbstractUser user = userService.findById(id, null)
        changeUser(user, attribute, cl)
    }

    @Authorize(authority = "ADMIN")
    @Authorize(authority = "USER_EDIT_ALL")
    @Authorize(authority = "USER_EDIT_SELF", expression = "@userService.getLoggedUser().username.equals(#arg0.username)")
    def changeUser(AbstractUser user, String attribute, def cl) {
        if (user == null) {
            log.error("Cannot find user.")
            return
        }

        if (user.hasProperty(attribute) == null) {
            log.error("User object does not have property [" + attribute + "]")
            return
        }

        user[attribute] = cl() as String
        userService.saveUser(user, null)
    }

    MessageResource inviteUser(String email) {
        NewUserRequest newUserRequest = new NewUserRequest()
        newUserRequest.email = email
        newUserRequest.groups = new HashSet<>()
        newUserRequest.processRoles = new HashSet<>()
        return inviteUser(newUserRequest)
    }

    MessageResource inviteUser(NewUserRequest newUserRequest) {
        AbstractUser user = registrationService.createNewUser(newUserRequest)
        if (user == null)
            return MessageResource.successMessage("Done")
        mailService.sendRegistrationEmail(user)

        mailAttemptService.mailAttempt(newUserRequest.email)
        return MessageResource.successMessage("Done")
    }

    void deleteUser(String email) {
        AbstractUser user = userService.findByEmail(email, null)
        if (user == null) {
            log.error("Cannot find user with email [" + email + "]")
            return
        }
        deleteUser(user)
    }

    void deleteUser(AbstractUser user) {
        Pageable pageable = PageRequest.of(0, paginationProperties.getBackendPageSize())
        Page<Task> tasksAssignedToUserPage = taskService.findByUser(pageable, user)
        while (tasksAssignedToUserPage.hasContent()) {
            taskService.cancelTasks(tasksAssignedToUserPage.getContent(), user)
            tasksAssignedToUserPage = taskService.findByUser(pageable, user)
        }

        QCase qCase = new QCase("case")
        Page<Case> casesAuthoredByUserPage = workflowService.search(qCase.author.eq(ActorTransformer.toActorRef(user)), pageable)
        while (casesAuthoredByUserPage.hasContent()) {
            casesAuthoredByUserPage.forEach({ aCase ->
                aCase.setAuthor(ActorTransformer.anonymizedActorRef())
                workflowService.save(aCase)
            })
            casesAuthoredByUserPage = workflowService.search(qCase.author.eq(ActorTransformer.toActorRef(user)), pageable)
        }
        userService.deleteUser(user)
    }

    AbstractUser findUserByEmail(String email) {
        Optional<AbstractUser> userOpt = userService.findUserByUsername(email, null)
        if (userOpt.isEmpty()) {
            log.error("Cannot find user with email [" + email + "]")
            return null
        } else {
            return userOpt.get()
        }
    }

    AbstractUser findUserById(String id) {
        AbstractUser user = userService.findById(id, null)
        if (user == null) {
            log.error("Cannot find user with id [" + id + "]")
            return null
        } else {
            return user
        }
    }

    Validation validation(String rule, I18nString message) {
        return new Validation(rule, message)
    }

    DynamicValidation dynamicValidation(String rule, I18nString message) {
        return new DynamicValidation(rule, message)
    }

    List<Case> findFilters(String userInput) {
        return filterSearchService.autocompleteFindFilters(userInput)
    }

    List<Case> findAllFilters() {
        return filterSearchService.autocompleteFindFilters("")
    }

    FileFieldValue exportFilters(Collection<String> filtersToExport) {
        if (filtersToExport.isEmpty()) {
            return null
        }
        return filterImportExportService.exportFiltersToFile(filtersToExport)
    }

    List<String> importFilters() {
        return filterImportExportService.importFilters()
    }

    File exportCasesToFile(Closure<Predicate> predicate, String pathName, ExportDataConfig config = null,
                           int pageSize = exportConfiguration.getMongoPageSize()) {
        File exportFile = new File(pathName)
        OutputStream out = exportCases(predicate, exportFile, config, pageSize)
        out.close()
        return exportFile
    }

    OutputStream exportCases(Closure<Predicate> predicate, File outFile, ExportDataConfig config = null,
                             int pageSize = exportConfiguration.getMongoPageSize()) {
        QCase qCase = new QCase("case")
        return exportService.fillCsvCaseData(predicate(qCase), outFile, config, pageSize)
    }

    File exportCasesToFile(List<CaseSearchRequest> requests, String pathName, ExportDataConfig config = null,
                           LoggedUser user = ActorTransformer.toLoggedUser(userService.getLoggedOrSystem()),
                           int pageSize = exportConfiguration.getMongoPageSize(),
                           Locale locale = LocaleContextHolder.getLocale(),
                           Boolean isIntersection = false) {
        File exportFile = new File(pathName)
        OutputStream out = exportCases(requests, exportFile, config, user, pageSize, locale, isIntersection)
        out.close()
        return exportFile
    }

    OutputStream exportCases(List<CaseSearchRequest> requests, File outFile, ExportDataConfig config = null,
                             LoggedUser user = ActorTransformer.toLoggedUser(userService.getLoggedOrSystem()),
                             int pageSize = exportConfiguration.getMongoPageSize(),
                             Locale locale = LocaleContextHolder.getLocale(),
                             Boolean isIntersection = false) {
        return exportService.fillCsvCaseData(requests, outFile, config, user, pageSize, locale, isIntersection)
    }

    File exportTasksToFile(Closure<Predicate> predicate, String pathName, ExportDataConfig config = null) {
        File exportFile = new File(pathName)
        OutputStream out = exportTasks(predicate, exportFile, config)
        out.close()
        return exportFile
    }

    OutputStream exportTasks(Closure<Predicate> predicate, File outFile, ExportDataConfig config = null, int pageSize = exportConfiguration.getMongoPageSize()) {
        QTask qTask = new QTask("task")
        return exportService.fillCsvTaskData(predicate(qTask), outFile, config, pageSize)
    }

    File exportTasksToFile(List<ElasticTaskSearchRequest> requests, String pathName, ExportDataConfig config = null,
                           LoggedUser user = ActorTransformer.toLoggedUser(userService.getLoggedOrSystem()),
                           int pageSize = exportConfiguration.getMongoPageSize(),
                           Locale locale = LocaleContextHolder.getLocale(),
                           Boolean isIntersection = false) {
        File exportFile = new File(pathName)
        OutputStream out = exportTasks(requests, exportFile, config, user, pageSize, locale, isIntersection)
        out.close()
        return exportFile
    }

    OutputStream exportTasks(List<ElasticTaskSearchRequest> requests, File outFile, ExportDataConfig config = null,
                             LoggedUser user = ActorTransformer.toLoggedUser(userService.getLoggedOrSystem()),
                             int pageSize = exportConfiguration.getMongoPageSize(),
                             Locale locale = LocaleContextHolder.getLocale(),
                             Boolean isIntersection = false) {
        return exportService.fillCsvTaskData(requests, outFile, config, user, pageSize, locale, isIntersection)
    }

    FileFieldInputStream getFileFieldStream(Case useCase, Task task, FileField field, boolean forPreview = false) {
        return this.dataService.getFile(useCase, field, forPreview)
    }

    /**
     * Action API case search function using Elasticsearch database
     * @param requests the CaseSearchRequest list
     * @param loggedUser the user who is searching for the requests
     * @param page the order of page to return. by default it returns the first page
     * @param pageable the page configuration that will contain the requests
     * @param locale the Locale to be used when searching for requests
     * @param isIntersection to decide null query handling
     * @return page of cases
     * */
    Page<Case> findCasesElastic(List<CaseSearchRequest> requests, LoggedUser loggedUser = ActorTransformer.toLoggedUser(userService.getLoggedOrSystem()),
                                int page = 1, int pageSize = 25, Locale locale = Locale.default, boolean isIntersection = false) {
        return elasticCaseService.search(requests, loggedUser, PageRequest.of(page, pageSize), locale, isIntersection)
    }

    /**
     * Action API case search function using Elasticsearch database
     * @param request case search request
     * @param page the order of page to return
     * @param loggedUser the user who is searching for the requests
     * @param pageable the page configuration that will contain the requests
     * @param locale the Locale to be used when searching for requests
     * @param isIntersection to decide null query handling
     * @return page of cases
     * */
    Page<Case> findCasesElastic(Map<String, Object> request, LoggedUser loggedUser = ActorTransformer.toLoggedUser(userService.getLoggedOrSystem()),
                                int page = 1, int pageSize = 25, Locale locale = Locale.default, boolean isIntersection = false) {
        List<CaseSearchRequest> requests = Collections.singletonList(new CaseSearchRequest(request))
        return findCasesElastic(requests, loggedUser, page, pageSize, locale, isIntersection)
    }

    /**
     * Action API case search function using Elasticsearch database
     * @param requests the CaseSearchRequest list
     * @param loggedUser the user who is searching for the requests
     * @param page the order of page to return. by default it returns the first page
     * @param pageable the page configuration that will contain the requests
     * @param locale the Locale to be used when searching for requests
     * @param isIntersection to decide null query handling
     * @return page of cases
     * */
    Page<Task> findTasks(List<ElasticTaskSearchRequest> requests, LoggedUser loggedUser = ActorTransformer.toLoggedUser(userService.getLoggedOrSystem()),
                         int page = 1, int pageSize = 25, Locale locale = Locale.default, boolean isIntersection = false) {
        return elasticTaskService.search(requests, loggedUser, PageRequest.of(page, pageSize), locale, isIntersection)
    }

    /**
     * Action API case search function using Elasticsearch database
     * @param request case search request
     * @param loggedUser the user who is searching for the requests
     * @param page the order of page to return. by default it returns the first page
     * @param pageable the page configuration that will contain the requests
     * @param locale the Locale to be used when searching for requests
     * @param isIntersection to decide null query handling
     * @return page of cases
     * */
    Page<Task> findTasks(Map<String, Object> request, LoggedUser loggedUser = ActorTransformer.toLoggedUser(userService.getLoggedOrSystem()),
                         int page = 1, int pageSize = 25, Locale locale = Locale.default, boolean isIntersection = false) {
        List<ElasticTaskSearchRequest> requests = Collections.singletonList(new ElasticTaskSearchRequest(request))
        return findTasks(requests, loggedUser, page, pageSize, locale, isIntersection)
    }

    List<Case> findDefaultFilters() {
        if (!filterConfigurationProperties.isCreateDefaultFilters()) {
            return []
        }
        return findCases({ it.processIdentifier.eq(FilterRunner.FILTER_PETRI_NET_IDENTIFIER).and(it.author.id.eq(userService.system.stringId)) })
    }

    /**
     * Creates filter instance of type {@value DefaultFiltersRunner#FILTER_TYPE_CASE}
     *
     * @param title filter case title
     * @param query elastic query for the view
     * @param icon filter case icon
     * @param allowedNets List of process identifiers
     * @param visibility Possible values: {@value DefaultFiltersRunner#FILTER_VISIBILITY_PRIVATE} or {@value DefaultFiltersRunner#FILTER_VISIBILITY_PUBLIC}
     * @param filterMetadata metadata for filter. If no value is provided, then default value is used: {@link #defaultFilterMetadata(String)}
     *
     * @return created {@link Case} instance of filter
     */
    @NamedVariant
    Case createCaseFilter(def title, String query, List<String> allowedNets,
                          String icon = "", String visibility = DefaultFiltersRunner.FILTER_VISIBILITY_PRIVATE, def filterMetadata = null) {
        return createFilter(title, query, DefaultFiltersRunner.FILTER_TYPE_CASE, allowedNets, icon, visibility, filterMetadata)
    }

    /**
     * Creates filter instance of type {@value DefaultFiltersRunner#FILTER_TYPE_TASK}
     *
     * @param title filter case title
     * @param query elastic query for the view
     * @param icon filter case icon
     * @param allowedNets List of process identifiers
     * @param visibility Possible values: {@value DefaultFiltersRunner#FILTER_VISIBILITY_PRIVATE} or {@value DefaultFiltersRunner#FILTER_VISIBILITY_PUBLIC}
     * @param filterMetadata metadata for filter. If no value is provided, then default value is used: {@link #defaultFilterMetadata(String)}
     *
     * @return created {@link Case} instance of filter
     */
    @NamedVariant
    Case createTaskFilter(def title, String query, List<String> allowedNets,
                          String icon = "", String visibility = DefaultFiltersRunner.FILTER_VISIBILITY_PRIVATE, def filterMetadata = null) {
        return createFilter(title, query, DefaultFiltersRunner.FILTER_TYPE_TASK, allowedNets, icon, visibility, filterMetadata)
    }

    /**
     * Creates filter instance.
     *
     * @param title filter case title
     * @param query elastic query for the view
     * @param type Filter type. Possible values: {@value DefaultFiltersRunner#FILTER_TYPE_CASE} or {@value DefaultFiltersRunner#FILTER_TYPE_TASK}
     * @param icon filter case icon
     * @param allowedNets List of process identifiers
     * @param visibility Possible values: {@value DefaultFiltersRunner#FILTER_VISIBILITY_PRIVATE} or {@value DefaultFiltersRunner#FILTER_VISIBILITY_PUBLIC}
     * @param filterMetadata metadata for filter. If no value is provided, then default value is used: {@link #defaultFilterMetadata(String)}
     *
     * @return created {@link Case} instance of filter
     */
    @NamedVariant
    Case createFilter(def title, String query, String type, List<String> allowedNets,
                      String icon, String visibility, def filterMetadata) {
        FilterBody body = new FilterBody()
        body.setTitle((title instanceof I18nString) ? title : new I18nString(title as String))
        body.setQuery(query)
        body.setType(type)
        body.setAllowedNets(allowedNets)
        body.setIcon(icon)
        body.setVisibility(visibility)
        body.setMetadata(filterMetadata)
        return menuItemService.createFilter(body)
    }

    /**
     * Changes data of provided filter instance. These attributes can be changed:
     * <ul>
     * <li> <code>changeFilter filter query { "processIdentifier:"my_process_id" }</code>
     * <li> <code>changeFilter filter visibility { "private" }</code>
     * <li> <code>changeFilter filter allowedNets { ["my_process_id1","my_process_id2"] }</code>
     * <li> <pre>changeFilter filter filterMetadata { [
     "searchCategories"       : [],
     "predicateMetadata"      : [],
     "filterType"             : "Case",
     "defaultSearchCategories": true,
     "inheritAllowedNets"     : false
     ] }</pre>
     * <li> <code>changeFilter filter title { new I18nString("New title") }</code>
     * <li> <code>changeFilter filter title { "New title" }</code>
     * <li> <code>changeFilter filter icon { "filter_alt" }</code>
     * <li> <code>changeFilter filter uri { "/my_node1/my_node2" }</code>
     * </ul>
     * @param filter {@link Case} instance of filter
     */
    def changeFilter(Case filter) {
        [query         : { cl ->
            updateFilter(filter, [
                    (DefaultFiltersRunner.FILTER_FIELD_ID): [
                            "type" : "enumeration_map",
                            "value": cl() as String
                    ]
            ])
        },
         visibility    : { cl ->
             updateFilter(filter, [
                     (DefaultFiltersRunner.FILTER_VISIBILITY_FIELD_ID): [
                             "type" : "enumeration_map",
                             "value": cl() as String
                     ]
             ])
         },
         allowedNets   : { cl ->
             String currentQuery = workflowService.findOne(filter.stringId).dataSet[DefaultFiltersRunner.FILTER_FIELD_ID].value
             updateFilter(filter, [
                     (DefaultFiltersRunner.FILTER_FIELD_ID): [
                             "type"       : "filter",
                             "value"      : currentQuery,
                             "allowedNets": cl() as List<String>
                     ]
             ])
         },
         filterMetadata: { cl ->
             String currentQuery = workflowService.findOne(filter.stringId).dataSet[DefaultFiltersRunner.FILTER_FIELD_ID].value
             updateFilter(filter, [
                     (DefaultFiltersRunner.FILTER_FIELD_ID): [
                             "type"          : "filter",
                             "value"         : currentQuery,
                             "filterMetadata": cl() as Map<String, Object>
                     ]
             ])
         },
         title         : { cl ->
             filter = workflowService.findOne(filter.stringId)
             def value = cl()
             filter.setTitle(value as String)
             filter.dataSet[DefaultFiltersRunner.FILTER_I18N_TITLE_FIELD_ID].value = (value instanceof I18nString) ? value : new I18nString(value as String)
             workflowService.save(filter)
         },
         icon          : { cl ->
             filter = workflowService.findOne(filter.stringId)
             def icon = cl() as String
             filter.setIcon(icon)
             workflowService.save(filter)
         }]
    }

    /**
     * deletes filter instance
     * Note: do not call this method if given instance is referenced in any menu_item instance
     * @param filter
     * @return
     */
    def deleteFilter(Case filter) {
        workflowService.deleteCase(new DeleteCaseParams(filter.stringId))
    }

    /**
     * create menu item for given filter instance
     * @param uri
     * @param identifier - unique item identifier
     * @param filter
     * @param groupName
     * @param allowedRoles ["role_import_id": "net_import_id"]
     * @param bannedRoles ["role_import_id": "net_import_id"]
     * @return
     */
    @Deprecated
    Case createMenuItem(String uri, String identifier, Case filter, String groupName, Map<String, String> allowedRoles,
                        Map<String, String> bannedRoles = [:], List<String> caseDefaultHeaders = [],
                        List<String> taskDefaultHeaders = [], Double order = null) {
        MenuItemBody body = new MenuItemBody(
                uri,
                identifier,
                filter.dataSet[FILTER_FIELD_I18N_FILTER_NAME].value as I18nString,
                null
        )
        body.setAllowedRoles(collectRolesForPreferenceItem(allowedRoles))
        body.setBannedRoles(collectRolesForPreferenceItem(bannedRoles))
        body.setUseCustomView(false)
        body.setUseTabbedView(true)
        body.setOrder(order)

        body.setView(createLegacyMenuItemViews(filter, caseDefaultHeaders, taskDefaultHeaders))

        return menuItemService.createMenuItem(body)
    }

    /**
     * create menu item for given filter instance
     * @param uri
     * @param identifier - unique item identifier
     * @param filter
     * @param groupName
     * @param allowedRoles
     * @param bannedRoles
     * @return
     */
    @Deprecated
    Case createMenuItem(String uri, String identifier, Case filter, String groupName, List<ProcessRole> allowedRoles,
                        List<ProcessRole> bannedRoles = [], List<String> caseDefaultHeaders = [],
                        List<String> taskDefaultHeaders = [], Double order = null) {
        MenuItemBody body = new MenuItemBody(
                uri,
                identifier,
                filter.dataSet[FILTER_FIELD_I18N_FILTER_NAME].value as I18nString,
                null
        )

        body.setAllowedRoles(collectRolesForPreferenceItem(allowedRoles))
        body.setBannedRoles(collectRolesForPreferenceItem(bannedRoles))
        body.setUseCustomView(false)
        body.setUseTabbedView(true)
        body.setOrder(order)

        body.setView(createLegacyMenuItemViews(filter, caseDefaultHeaders, taskDefaultHeaders))

        return menuItemService.createMenuItem(body)
    }

    /**
     * create menu item for given filter instance
     * @param uri
     * @param identifier - unique item identifier
     * @param filter
     * @param groupName
     * @param allowedRoles ["role_import_id": "net_import_id"]
     * @param bannedRoles ["role_import_id": "net_import_id"]
     * @param group - if null, default group is used
     * @return
     */
    @Deprecated
    Case createMenuItem(String uri, String identifier, Case filter, Map<String, String> allowedRoles,
                        Map<String, String> bannedRoles = [:], Case group = null,
                        List<String> caseDefaultHeaders = [], List<String> taskDefaultHeaders = [],
                        Double order = null) {
        MenuItemBody body = new MenuItemBody(
                uri,
                identifier,
                filter.dataSet[FILTER_FIELD_I18N_FILTER_NAME].value as I18nString,
                null
        )

        body.setAllowedRoles(collectRolesForPreferenceItem(allowedRoles))
        body.setBannedRoles(collectRolesForPreferenceItem(bannedRoles))
        body.setUseCustomView(false)
        body.setUseTabbedView(true)
        body.setOrder(order)

        body.setView(createLegacyMenuItemViews(filter, caseDefaultHeaders, taskDefaultHeaders))

        return menuItemService.createMenuItem(body)
    }

    /**
     * create menu item for given filter instance
     * @param uri
     * @param identifier - unique item identifier
     * @param filter
     * @param allowedRoles
     * @param bannedRoles
     * @param group - if null, default group is used
     * @return
     */
    @Deprecated
    Case createMenuItem(String uri, String identifier, Case filter, List<ProcessRole> allowedRoles,
                        List<ProcessRole> bannedRoles = [], Case group = null,
                        List<String> caseDefaultHeaders = [], List<String> taskDefaultHeaders = [],
                        Double order = null) {
        MenuItemBody body = new MenuItemBody(
                uri,
                identifier,
                filter.dataSet[FILTER_FIELD_I18N_FILTER_NAME].value as I18nString,
                null
        )

        body.setAllowedRoles(collectRolesForPreferenceItem(allowedRoles))
        body.setBannedRoles(collectRolesForPreferenceItem(bannedRoles))
        body.setUseCustomView(false)
        body.setUseTabbedView(true)
        body.setOrder(order)

        body.setView(createLegacyMenuItemViews(filter, caseDefaultHeaders, taskDefaultHeaders))

        return menuItemService.createMenuItem(body)
    }

    /**
     * Creates item in menu with given parameters
     *
     * @param uri resource where the item is located in
     * @param identifier unique identifier of item
     * @param name displayed label in menu and tab
     * @param icon displayed icon in menu and tab
     * @param filter Case instance of filter.xml
     * @param allowedRoles Map of roles, which have access to the item. Key is role_id in XML and value is process
     * identifier where the role exists
     * @param bannedRoles Map of roles, which don't have access to the item. Key is role_id in XML and value is process
     * identifier where the role exists
     * @param caseDefaultHeaders List of headers displayed in case view
     * @param taskDefaultHeaders List of headers displayed in task view
     * @param order optional ascending menu order; items without a value are displayed after ordered items
     *
     * @return created Case of menu_item
     * */
    @NamedVariant
    Case createMenuItem(String uri, String identifier, def name, String icon = "filter_none", Case filter = null,
                        Map<String, String> allowedRoles = [:], Map<String, String> bannedRoles = [:],
                        List<String> caseDefaultHeaders = [], List<String> taskDefaultHeaders = [],
                        Double order = null) {
        MenuItemBody body = new MenuItemBody(
                uri,
                identifier,
                (name instanceof I18nString) ? name : new I18nString(name as String),
                icon
        )

        body.setAllowedRoles(collectRolesForPreferenceItem(allowedRoles))
        body.setBannedRoles(collectRolesForPreferenceItem(bannedRoles))
        body.setUseCustomView(false)
        body.setUseTabbedView(true)
        body.setOrder(order)

        body.setView(createLegacyMenuItemViews(filter, caseDefaultHeaders, taskDefaultHeaders))

        return menuItemService.createMenuItem(body)
    }

    /**
     * Changes data of provided menu_item instance. These attributes can be changed:
     * <ul>
     * <li> <code>changeMenuItem item allowedRoles { ["role_1":"my_process_id"] }</code>
     * <li> <code>changeMenuItem item bannedRoles { ["role_1":"my_process_id"] }</code>
     * <li> <code>changeMenuItem item uri { "/my_node1/my_node2" }</code>
     * <li> <code>changeMenuItem item title { new I18nString("New title") }</code>
     * <li> <code>changeMenuItem item title { "New title" }</code>
     * <li> <code>changeMenuItem item menuIcon { "filter_alt" }</code>
     * <li> <code>changeMenuItem item order { 0 }</code>
     * <li> <code>changeMenuItem item tabIcon { "filter_none" }</code>
     * </ul>
     * @param item {@link Case} instance of menu_item.xml
     */
    def changeMenuItem(Case item) {
        [allowedRoles      : { cl ->
            updateMenuItemRoles(item, cl as Closure, MenuItemConstants.FIELD_ALLOWED_ROLES)
        },
         bannedRoles       : { cl ->
             updateMenuItemRoles(item, cl as Closure, MenuItemConstants.FIELD_BANNED_ROLES)
         },
         uri               : { cl ->
             def uri = cl() as String
             def aCase = useCase
             if (useCase == null || item.stringId != useCase.stringId) {
                 aCase = workflowService.findOne(item.stringId)
             }
             moveMenuItem(aCase, uri)
         },
         title             : { cl ->
             def value = cl()
             I18nString newName = (value instanceof I18nString) ? value : new I18nString(value as String)
             setData(MenuItemConstants.TRANS_SETTINGS_ID, item, [
                     (MenuItemConstants.FIELD_MENU_NAME): ["type": "i18n", "value": newName]
             ])
         },
         menuIcon          : { cl ->
             def value = cl()
             setData(MenuItemConstants.TRANS_SETTINGS_ID, item, [
                     (MenuItemConstants.FIELD_MENU_ICON): ["type": "text", "value": value]
             ])
         },
         order             : { cl ->
             Double value = validateMenuOrder(cl())
             setData(MenuItemConstants.TRANS_SETTINGS_ID, item, [
                     (MenuItemConstants.FIELD_ORDER): ["type": "number", "value": value]
             ])
         },
         tabIcon           : { cl ->
             def value = cl()
             setData(MenuItemConstants.TRANS_SETTINGS_ID, item, [
                     (MenuItemConstants.FIELD_TAB_ICON): ["type": "text", "value": value]
             ])
         },
         useCustomView     : { cl ->
             def value = cl()
             setData(MenuItemConstants.TRANS_SETTINGS_ID, item, [
                     (MenuItemConstants.FIELD_USE_CUSTOM_VIEW): ["type": "boolean", "value": value]
             ])
         },
         customViewSelector: { cl ->
             def value = cl()
             setData(MenuItemConstants.TRANS_SETTINGS_ID, item, [
                     (MenuItemConstants.FIELD_CUSTOM_VIEW_SELECTOR): ["type": "text", "value": value]
             ])
         }]

    }

    /**
     * Changes the optional ascending order of an existing menu item. A {@code null} value clears the order.
     *
     * @param item menu item instance to update
     * @param order optional finite number
     * @return outcome of the set-data event
     */
    def changeMenuItemOrder(Case item, def order) {
        if (item == null) {
            throw new IllegalArgumentException("Menu item must not be null.")
        }
        Double value = validateMenuOrder(order)
        return setData(MenuItemConstants.TRANS_SETTINGS_ID, item, [
                (MenuItemConstants.FIELD_ORDER): ["type": "number", "value": value]
        ])
    }

    /**
     * Finds a menu item by its unique identifier and changes its optional ascending order.
     *
     * @param menuItemIdentifier unique menu item identifier
     * @param order optional finite number; {@code null} clears the order
     * @return outcome of the set-data event
     */
    def changeMenuItemOrder(String menuItemIdentifier, def order) {
        Case item = findMenuItem(menuItemIdentifier)
        if (item == null) {
            throw new IllegalArgumentException("Menu item [$menuItemIdentifier] does not exist.")
        }
        return changeMenuItemOrder(item, order)
    }

    /**
     * Returns process-backed children in the order used by the menu. Numeric order has priority and childItemIds is
     * used as a stable fallback.
     */
    List<Case> getOrderedMenuItemChildren(Case parentItem) {
        return menuItemService.getOrderedMenuItemChildren(parentItem)
    }

    /**
     * Moves an item one position up or down among process-backed siblings and keeps numeric and fallback order in sync.
     */
    boolean moveMenuItemInOrder(Case item, int offset) {
        def moveOutcomes = menuItemService.moveMenuItemInOrder(item, offset)
        moveOutcomes.each { outcome -> addSetDataOutcomeToOutcomes(outcome) }
        return !moveOutcomes.empty
    }

    void updateMenuItemRoles(Case item, Closure cl, String roleFieldId) {
        item = workflowService.findOne(item.stringId)
        def roles = cl()
        def dataField = item.dataSet[roleFieldId]
        if (roles instanceof List) {
            if (roles.isEmpty() || roles.every { it instanceof ProcessRole }) {
                dataField.options = collectRolesForPreferenceItem(roles as List<ProcessRole>)
            }
        } else if (roles instanceof Map) {
            dataField.options = collectRolesForPreferenceItem(roles as Map<String, String>)
        }
        workflowService.save(item)
    }

    private static Double validateMenuOrder(def value) {
        if (value == null) {
            return null
        }
        if (!(value instanceof Number)) {
            throw new IllegalArgumentException("Menu item order must be numeric.")
        }
        Double order = (value as Number).doubleValue()
        if (!Double.isFinite(order)) {
            throw new IllegalArgumentException("Order must be finite");
        }
        return order
    }

    /**
     * delete menu item (referenced filter instance will not be deleted)
     * @param item
     * @return
     */
    def deleteMenuItem(Case item) {
        async.run {
            workflowService.deleteCase(new DeleteCaseParams(item.stringId))
        }
    }

    /**
     * simplifies the process of creating a filter, menu item
     * @param uri
     * @param identifier - unique identifier of menu item
     * @param title
     * @param query
     * @param icon
     * @param type - "Case" or "Task"
     * @param allowedNets
     * @param groupName - name of group to add menu item to
     * @param allowedRoles
     * @param bannedRoles
     * @param visibility - "private" or "public"
     * @return
     */
    @Deprecated
    Case createFilterInMenu(String uri, String identifier, def title, String query, String type,
                            List<String> allowedNets,
                            String groupName,
                            Map<String, String> allowedRoles = [:],
                            Map<String, String> bannedRoles = [:],
                            List<String> defaultHeaders = [],
                            String icon = "",
                            String visibility = DefaultFiltersRunner.FILTER_VISIBILITY_PRIVATE) {
        FilterBody filterBody = new FilterBody()
        filterBody.setTitle((title instanceof I18nString) ? title : new I18nString(title as String))
        filterBody.setQuery(query)
        filterBody.setType(type)
        filterBody.setAllowedNets(allowedNets)
        filterBody.setIcon(icon)
        filterBody.setVisibility(visibility)
        Case filter = menuItemService.createFilter(filterBody)
        Case menuItem = createMenuItem(uri, identifier, filter, groupName, allowedRoles, bannedRoles, defaultHeaders)
        return menuItem
    }

    /**
     * simplifies the process of creating a filter, menu item
     * @param uri
     * @param identifier - unique identifier of menu item
     * @param title
     * @param query
     * @param icon
     * @param type - "Case" or "Task"
     * @param allowedNets
     * @param allowedRoles
     * @param bannedRoles
     * @param visibility - "private" or "public"
     * @param orgGroup - group to add item to, if null default group is used
     * @return
     */
    @Deprecated
    Case createFilterInMenu(String uri, String identifier, def title, String query, String type, List<String> allowedNets,
                            Map<String, String> allowedRoles = [:],
                            Map<String, String> bannedRoles = [:],
                            List<String> defaultHeaders,
                            String icon = "",
                            String visibility = DefaultFiltersRunner.FILTER_VISIBILITY_PRIVATE,
                            Case orgGroup = null) {
        FilterBody filterBody = new FilterBody()
        filterBody.setTitle((title instanceof I18nString) ? title : new I18nString(title as String))
        filterBody.setQuery(query)
        filterBody.setType(type)
        filterBody.setAllowedNets(allowedNets)
        filterBody.setIcon(icon)
        filterBody.setVisibility(visibility)
        Case filter = menuItemService.createFilter(filterBody)
        Case menuItem = createMenuItem(uri, identifier, filter, allowedRoles, bannedRoles, orgGroup, defaultHeaders)
        return menuItem
    }

    /**
     * Creates filter and menu_item instances with given parameters.
     *
     * @param uri resource where the item is located in
     * @param itemIdentifier unique identifier of item
     * @param itemAndFilterName displayed label in menu and tab
     * @param filterQuery elastic query for filter
     * @param filterType type of filter. Possible values: {@value DefaultFiltersRunner#FILTER_TYPE_CASE} or
     * {@value DefaultFiltersRunner#FILTER_TYPE_TASK}
     * @param filterVisibility possible values: {@value DefaultFiltersRunner#FILTER_VISIBILITY_PRIVATE} or
     * {@value DefaultFiltersRunner#FILTER_VISIBILITY_PUBLIC}
     * @param filterAllowedNets List of allowed nets. Element of list is process identifier
     * @param itemAndFilterIcon displayed icon in menu and tab
     * @param itemAllowedRoles Map of roles, which have access to the item. Key is role_id in XML and value is process
     * identifier where the role exists
     * @param itemBannedRoles Map of roles, which don't have access to the item. Key is role_id in XML and value is process
     * identifier where the role exists
     * @param itemCaseDefaultHeaders List of headers displayed in case view
     * @param itemTaskDefaultHeaders List of headers displayed in task view
     * @param filterMetadata metadata for filter. If no value is provided, then default value is used: {@link #defaultFilterMetadata(String)}
     * @param order optional ascending menu order; items without a value are displayed after ordered items
     *
     * @return created {@link Case} instance of menu_item
     * */
    @NamedVariant
    Case createFilterInMenu(String uri, String itemIdentifier, def itemAndFilterName, String filterQuery,
                            String filterType, String filterVisibility, List<String> filterAllowedNets = [],
                            String itemAndFilterIcon = "filter_none", Map<String, String> itemAllowedRoles = [:],
                            Map<String, String> itemBannedRoles = [:], List<String> itemCaseDefaultHeaders = [],
                            List<String> itemTaskDefaultHeaders = [], def filterMetadata = null,
                            Double order = null) {
        FilterBody filterBody = new FilterBody()
        filterBody.setTitle((itemAndFilterName instanceof I18nString) ? itemAndFilterName : new I18nString(itemAndFilterName as String))
        filterBody.setQuery(filterQuery)
        filterBody.setType(filterType)
        filterBody.setAllowedNets(filterAllowedNets)
        filterBody.setIcon(itemAndFilterIcon)
        filterBody.setVisibility(filterVisibility)
        filterBody.setMetadata(filterMetadata as Map<String, Object>)
        Case filter = menuItemService.createFilter(filterBody)
        Case menuItem = createMenuItem(uri, itemIdentifier, itemAndFilterName, itemAndFilterIcon, filter, itemAllowedRoles,
                itemBannedRoles, itemCaseDefaultHeaders, itemTaskDefaultHeaders, order)
        return menuItem
    }

    /**
     * Creates filter and menu_item instances with given parameters.
     *
     * @param body configuration class for menu item creation
     * @param filterQuery elastic query for filter
     * @param filterType type of filter. Possible values: {@value DefaultFiltersRunner#FILTER_TYPE_CASE} or
     * {@value DefaultFiltersRunner#FILTER_TYPE_TASK}
     * @param filterVisibility possible values: {@value DefaultFiltersRunner#FILTER_VISIBILITY_PRIVATE} or
     * {@value DefaultFiltersRunner#FILTER_VISIBILITY_PUBLIC}
     * @param filterAllowedNets List of allowed nets. Element of list is process identifier
     * @param filterMetadata metadata for filter. If no value is provided, then default value is used: {@link #defaultFilterMetadata(String)}
     *
     * @return created {@link Case} instance of menu_item
     * */
    Case createFilterInMenu(MenuItemBody body, String filterQuery, String filterType, String filterVisibility,
                            List<String> filterAllowedNets = [], def filterMetadata = null) {
        FilterBody filterBody = new FilterBody()
        filterBody.setTitle(body.menuName)
        filterBody.setQuery(filterQuery)
        filterBody.setType(filterType)
        filterBody.setAllowedNets(filterAllowedNets)
        filterBody.setIcon(body.menuIcon)
        filterBody.setVisibility(filterVisibility)
        filterBody.setMetadata(filterMetadata as Map<String, Object>)

        body.setView(createLegacyMenuItemViews(filterBody))
        body.setUseTabbedView(true)

        Case menuItem = createMenuItem(body)
        return menuItem
    }

    Case createMenuItem(MenuItemBody body) {
        return menuItemService.createMenuItem(body)
    }

    Case getOrCreateMenuItem(MenuItemBody body) {
        String identifier = MenuItemUtils.sanitize(body.getIdentifier())

        if (menuItemService.existsMenuItem(identifier)) {
            return menuItemService.findMenuItem(identifier)
        }
        return menuItemService.createMenuItem(body)
    }

    protected static ViewBody createSingleTaskViewBody(MenuItemBody body, String filterQuery, String transitionId, List<String> filterAllowedNets = [],
                                                       List<String> defaultHeaders = null, String filterType = "Case",
                                                       String filterVisibility = "private", def filterMetadata = null) {
        ViewBody caseViewBody = new TabbedCaseViewBody()
        FilterBody filterBody = new FilterBody()
        filterBody.setTitle(body.menuName)
        filterBody.setQuery(filterQuery)
        filterBody.setType(filterType)
        filterBody.setAllowedNets(filterAllowedNets)
        filterBody.setIcon(body.menuIcon)
        filterBody.setVisibility(filterVisibility)
        filterBody.setMetadata(filterMetadata as Map<String, Object>)
        caseViewBody.setFilterBody(filterBody)
        caseViewBody.setAllowHeaderTableMode(true)
        caseViewBody.setShowCreateCaseButton(false)
        caseViewBody.setShowMoreMenu(true)
        resolveDefaultHeaders(caseViewBody, defaultHeaders)

        TabbedSingleTaskViewBody taskViewBody = new TabbedSingleTaskViewBody()
        taskViewBody.setTransitionId(transitionId)
        caseViewBody.setChainedView(taskViewBody)

        FilterBody filterTaskBody = new FilterBody()
        filterTaskBody.setTitle(body.menuName)
        filterTaskBody.setQuery("") // TODO case id and transition id
        filterTaskBody.setType("Task")
        filterTaskBody.setAllowedNets(filterAllowedNets)
        filterTaskBody.setIcon(body.menuIcon)
        filterTaskBody.setVisibility(filterVisibility)
        filterTaskBody.setMetadata(filterMetadata as Map<String, Object>)
        taskViewBody.setFilterBody(filterTaskBody)

        return caseViewBody
    }

    protected static ViewBody createDefaultViewBody(MenuItemBody body, String filterQuery, List<String> filterAllowedNets = [],
                                                    List<String> defaultHeaders = null, String filterType = "Case",
                                                    String filterVisibility = "private", def filterMetadata = null) {

        FilterBody filterBody = new FilterBody()
        filterBody.setTitle(body.menuName)
        filterBody.setQuery(filterQuery)
        filterBody.setType(filterType)
        filterBody.setAllowedNets(filterAllowedNets)
        filterBody.setIcon(body.menuIcon)
        filterBody.setVisibility(filterVisibility)
        filterBody.setMetadata(filterMetadata as Map<String, Object>)

        TabbedTaskViewBody taskViewBody = new TabbedTaskViewBody()
        taskViewBody.setShowMoreMenu(false)
        taskViewBody.setViewSearchType("hidden")
        taskViewBody.setUseDefaultHeaders(false)
        taskViewBody.setDefaultHeaders(["meta-caseTitleSortable", "meta-title", "meta-user", "meta-assign-date"])

        ViewBody caseViewBody = new TabbedCaseViewBody()
        caseViewBody.setChainedView(taskViewBody)
        caseViewBody.setFilterBody(filterBody)
        caseViewBody.setAllowHeaderTableMode(true)
        caseViewBody.setShowCreateCaseButton(false)
        caseViewBody.setShowMoreMenu(true)
        resolveDefaultHeaders(caseViewBody, defaultHeaders)

        return caseViewBody
    }

    protected static void resolveDefaultHeaders(TabbedCaseViewBody viewBody, List<String> defaultHeaders) {
        if (defaultHeaders == null) {
            viewBody.setUseDefaultHeaders(false)
        } else {
            viewBody.setUseDefaultHeaders(true)
            viewBody.setDefaultHeaders(defaultHeaders)
        }
    }

    protected ViewBody createLegacyMenuItemViews(Case filterCase, List<String> caseDefaultHeaders = null,
                                                 List<String> taskDefaultHeaders = null) {
        FilterBody body = new FilterBody(filterCase)
        body.setType((String) filterCase?.getFieldValue("filter_type"))
        return createLegacyMenuItemViews(body, caseDefaultHeaders, taskDefaultHeaders)
    }

    protected ViewBody createLegacyMenuItemViews(FilterBody filterBody, List<String> caseDefaultHeaders = null,
                                                 List<String> taskDefaultHeaders = null) {
        if (filterBody.getType() == "Case") {
            ViewBody caseView = new TabbedCaseViewBody()
            caseView.setFilterBody(filterBody)
            resolveDefaultHeaders(caseView, caseDefaultHeaders)
            caseView.setRequireTitleInCreation(true)

            ViewBody taskView = new TabbedTaskViewBody()
            taskView.setDefaultHeaders(taskDefaultHeaders)
            caseView.setChainedView(taskView)

            return caseView
        } else if (filterBody.getType() == "Task") {
            ViewBody taskView = new TabbedTaskViewBody()
            taskView.setFilterBody(filterBody)
            taskView.setDefaultHeaders(taskDefaultHeaders)
            return taskView
        }
        return null
    }

    protected String nameFromPath(String path) {
        if (path == null || path == MenuItemConstants.PATH_SEPARATOR || path.length() == 0) {
            return ""
        }
        if (path.lastIndexOf(MenuItemConstants.PATH_SEPARATOR) == 0) {
            return path.replace(MenuItemConstants.PATH_SEPARATOR, "")
        }
        return path.substring(path.lastIndexOf(MenuItemConstants.PATH_SEPARATOR))
    }

    protected String parentPath(String path) {
        if (path == null || path == MenuItemConstants.PATH_SEPARATOR || path.length() == 0 || path.lastIndexOf(MenuItemConstants.PATH_SEPARATOR) == 0) {
            return MenuItemConstants.PATH_SEPARATOR
        }
        return path.substring(0, path.lastIndexOf(MenuItemConstants.PATH_SEPARATOR))
    }

    protected boolean hasParent(String path) {
        if (path == null || path == MenuItemConstants.PATH_SEPARATOR || path.length() == 0) {
            return false
        }
        return true
    }

    /**
     * Changes location of menu item. If non-existing location is provided, the new location is created and then the
     * item is moved. Cyclic destination path is forbidden (f.e. from <code>"/my_node"</code> to
     * <code>"/my_node/my_node2"</code>
     *
     * @param item Instance of menu_item to be moved
     * @param destUri destination path where the item will be moved. F.e. <code>"/my_new_node"</code>
     * */
    void moveMenuItem(Case item, String destUri) {
        menuItemService.moveItem(item, destUri)
    }

    /**
     * Duplicates menu item. It creates new menu_item instance with the same dataSet as the provided
     * item instance. The only difference is in title, menu_item_identifier and associations. Configuration cases are
     * duplicated as well.
     *
     * @param originItem Menu item instance, which is duplicated
     * @param newTitle Title of menu item, that is displayed in menu and tab. Cannot be empty or null.
     * @param newIdentifier unique menu item identifier
     *
     * @return duplicated {@link Case} instance of menu_item
     *
     * @throws IllegalArgumentException if the input data are invalid or the menu item of the new identifier already
     * exists
     * */
    Case duplicateMenuItem(Case originItem, I18nString newTitle, String newIdentifier) {
        return menuItemService.duplicateItem(originItem, newTitle, newIdentifier)
    }

    /**
     * Finds filter by name
     *
     * @param name Title of the filter
     *
     * @return found filter instance. Can be null
     */
    Case findFilter(String name) {
        return findCaseElastic("processIdentifier:$FilterRunner.FILTER_PETRI_NET_IDENTIFIER AND title.keyword:\"$name\"" as String)
    }

    /**
     * Finds menu item by unique identifier
     *
     * @param menuItemIdentifier unique menu item identifier
     *
     * @return found menu_item instance. Can be null
     */
    Case findMenuItem(String menuItemIdentifier) {
        return menuItemService.findMenuItem(menuItemIdentifier)
    }

    /**
     * @param path
     *
     * @return folder menu item case by provided path
     * */
    Case findFolderCase(String path) {
        return menuItemService.findFolderCase(path)
    }

    /**
     * Checks the menu item existence.
     *
     * @param menuItemIdentifier unique menu item identifier
     *
     * @return true if the item exists
     * */
    boolean existsMenuItem(String menuItemIdentifier) {
        return menuItemService.existsMenuItem(menuItemIdentifier)
    }

    /**
     * find menu item by uri and name in default group
     * @param uri
     * @param name
     * @return
     */
    Case findMenuItem(String uri, String name) {
        return menuItemService.findMenuItem(uri, name)
    }

    /**
     * find menu item by uri, title and name of group
     * @param uri
     * @param name
     * @param groupName
     * @return
     */
    @Deprecated
    Case findMenuItem(String uri, String name, String groupName) {
        return findMenuItem(uri, name)
    }

    /**
     *
     * @param uri
     * @param name
     * @param orgGroup
     * @return
     */
    @Deprecated
    Case findMenuItemInGroup(String uri, String name, Case orgGroup) {
        return findMenuItem(uri, name)
    }

    Case createDashboardManagement(DashboardManagementBody body) {
        return dashboardManagementService.createDashboardManagement(body)
    }

    Case createDashboardItem(DashboardItemBody body) {
        return dashboardItemService.getOrCreate(body)
    }

    Case findDashboardManagement(String identifier) {
        return dashboardManagementService.findDashboardManagement(identifier)
    }

    Case findDashboardItem(String identifier) {
        return dashboardItemService.findById(identifier)
    }

    Case updateDashboardManagement(Case managementCase, DashboardManagementBody body) {
        return dashboardManagementService.updateDashboardManagement(managementCase, body)
    }

    Case updateDashboardItem(Case itemCase, DashboardItemBody body) {
        return dashboardItemService.update(itemCase, body)
    }

    /**
     * search elastic with string query for first occurrence
     * @param query string with search conditions
     * @return one case which match search condition or null
     */
    Case findCaseElastic(String query) {
        def result = findCasesElastic(query, PageRequest.of(0, 1))
        return result ? result[0] : null
    }

    /**
     * search elastic with string query for cases and default page size of 100 cases
     * @param query string with search conditions
     * @param pageSize optional parameter which decides number of returned elements
     * @return list of cases (default max 100) which match condition
     */
    List<Case> findCasesElastic(String query, int pageSize = 100) {
        this.findCasesElastic(query, PageRequest.of(0, pageSize))
    }

    /**
     * search elastic with string query for cases
     * @param query string with search conditions
     * @param pageable object which decides page size, page number and order of elements
     * @return list of cases (size and order depends on pageable object) which match condition
     */
    List<Case> findCasesElastic(String query, Pageable pageable) {
        CaseSearchRequest request = new CaseSearchRequest()
        request.query = query
        List<Case> result = elasticCaseService.search([request], ActorTransformer.toLoggedUser(userService.getSystem()), pageable, LocaleContextHolder.locale, false).content
        return result
    }

    /**
     * find count of cases which match condition
     * @param query string with search conditions
     * @return number of cases which match condition
     */
    long countCasesElastic(String query) {
        CaseSearchRequest request = new CaseSearchRequest()
        request.query = query
        return elasticCaseService.count([request], ActorTransformer.toLoggedUser(userService.getSystem()), LocaleContextHolder.locale, false)
    }

    @Deprecated
    private Case findMenuItemByUriNameProcessAndGroup(String uri, String name, Case orgGroup) {
        return findMenuItem(uri, name)
    }

    Map<String, I18nString> collectRolesForPreferenceItem(List<ProcessRole> roles) {
        return roles.collectEntries { ProcessRole role ->
            if (role.isGlobal()) {
                return [(role.importId + ":" + GLOBAL_ROLE), ("$role.name (🌍 Global role)" as String)]
            } else {
                PetriNet net = petriNetService.get(new ObjectId(role.processId))
                return [(role.importId + ":" + net.identifier), ("$role.name ($net.title)" as String)]
            }
        } as Map<String, I18nString>
    }

    Map<String, I18nString> collectRolesForPreferenceItem(Map<String, String> roles) {
        Map<String, PetriNet> temp = [:]
        return roles.collectEntries { entry ->
            if (entry.value == GLOBAL_ROLE) {
                List<ProcessRole> roleList = processRoleService.findAllByImportId(ProcessRole.GLOBAL + entry.key, Pageable.ofSize(1)).getContent()
                if (roleList.isEmpty()) {
                    return
                }
                ProcessRole role = roleList.getFirst()
                return [(role.importId + ":" + GLOBAL_ROLE), ("$role.name (🌍 Global role)" as String)]
            } else {
                if (!temp.containsKey(entry.value)) {
                    temp.put(entry.value, petriNetService.getDefaultVersionByIdentifier(entry.value))
                }
                PetriNet net = temp[entry.value]
                if (net == null) {
                    throw new IllegalArgumentException("The process with identifier [%s] could not be found when collecting roles."
                            .formatted(entry.value))
                }
                ProcessRole role = net.roles.find { it.value.importId == entry.key }.value
                return [(role.importId + ":" + net.identifier), ("$role.name ($net.title)" as String)]
            }
        } as Map<String, I18nString>
    }

    private void updateFilter(Case filter, Map dataSet) {
        setData(DefaultFiltersRunner.DETAILS_TRANSITION, filter, dataSet)
    }

    I18nString i18n(String value, Map<String, String> translations) {
        return new I18nString(value, translations)
    }

    @Deprecated
    Map<String, Case> createMenuItem(String id, String uri, String query, String icon, String title,
                                     List<String> allowedNets, Map<String, String> roles,
                                     Map<String, String> bannedRoles = [:], Case group = null,
                                     List<String> defaultHeaders = [], Double order = null) {
        if (existsMenuItem(id)) {
            log.info("$id menu exists")
            return null
        }
        Case filter = createCaseFilter(title, query, allowedNets, icon, DefaultFiltersRunner.FILTER_VISIBILITY_PRIVATE)
        Case menu = createMenuItem(uri, id, filter, roles, bannedRoles, group, defaultHeaders, [], order)
        return [
                "filter"  : filter,
                "menuItem": menu
        ]
    }

    @Deprecated
    Map<String, Case> createTaskMenuItem(String id, String uri, String query, String icon, String title,
                                         List<String> allowedNets, Map<String, String> roles, Case group = null,
                                         List<String> defaultHeaders = [], Double order = null) {
        if (existsMenuItem(id)) {
            log.info("$id menu exists")
            return null
        }
        Case filter = createTaskFilter(title, query, allowedNets, icon, DefaultFiltersRunner.FILTER_VISIBILITY_PRIVATE)
        Case menu = createMenuItem(uri, id, filter, roles, [:], group, defaultHeaders, [], order)
        return [
                "filter"  : filter,
                "menuItem": menu
        ]
    }

    @Deprecated
    Case createOrUpdateCaseMenuItem(String id, String uri, String query, String icon, String title,
                                    List<String> allowedNets, Map<String, String> roles = [:],
                                    Map<String, String> bannedRoles = [:], Case group = null,
                                    List<String> defaultHeaders = [], Double order = null) {
        return createOrUpdateMenuItemAndFilter(uri, id, title, query, DefaultFiltersRunner.FILTER_TYPE_CASE,
                DefaultFiltersRunner.FILTER_VISIBILITY_PRIVATE, allowedNets, icon, roles, bannedRoles, defaultHeaders,
                [], null, order)
    }

    @Deprecated
    Case createOrUpdateTaskMenuItem(String id, String uri, String query, String icon, String title,
                                    List<String> allowedNets, Map<String, String> roles = [:],
                                    Map<String, String> bannedRoles = [:], Case group = null,
                                    List<String> defaultHeaders = [], Double order = null) {
        return createOrUpdateMenuItemAndFilter(uri, id, title, query, DefaultFiltersRunner.FILTER_TYPE_TASK,
                DefaultFiltersRunner.FILTER_VISIBILITY_PRIVATE, allowedNets, icon, roles, bannedRoles, defaultHeaders,
                [], null, order)
    }

    @Deprecated
    Case createOrUpdateMenuItem(String id, String uri, String type, String query, String icon, String title, List<String> allowedNets,
                                Map<String, String> roles = [:], Map<String, String> bannedRoles = [:], Case group = null,
                                List<String> defaultHeaders = [], Double order = null) {
        MenuItemBody body = new MenuItemBody(uri, id, title, icon)
        body.setAllowedRoles(collectRolesForPreferenceItem(roles))
        body.setBannedRoles(collectRolesForPreferenceItem(bannedRoles))
        body.setUseTabbedView(true)
        body.setOrder(order)

        FilterBody filterBody = new FilterBody()
        filterBody.setTitle(new I18nString(title as String))
        filterBody.setQuery(query)
        filterBody.setType(type)
        filterBody.setAllowedNets(allowedNets)
        filterBody.setIcon(icon)
        filterBody.setVisibility(DefaultFiltersRunner.FILTER_VISIBILITY_PRIVATE)

        body.setView(createLegacyMenuItemViews(filterBody, defaultHeaders))
        return menuItemService.createOrUpdateMenuItem(body)
    }

    /**
     * Creates or updates menu item with given identifier.
     *
     * @param uri resource where the item is located in
     * @param identifier unique identifier of item
     * @param name displayed label in menu and tab
     * @param icon displayed icon in menu and tab
     * @param filter Case instance of filter.xml
     * @param allowedRoles Map of roles, which have access to the item. Key is role_id in XML and value is process
     * identifier where the role exists
     * @param bannedRoles Map of roles, which don't have access to the item. Key is role_id in XML and value is process
     * identifier where the role exists
     * @param caseDefaultHeaders List of headers displayed in case view
     * @param taskDefaultHeaders List of headers displayed in task view
     * @param order optional ascending menu order; items without a value are displayed after ordered items
     *
     * @return created or updated menu item instance
     * */
    @Deprecated(since = "6.5.0")
    Case createOrUpdateMenuItem(String uri, String identifier, def name, String icon = "filter_none", Case filter = null,
                                Map<String, String> allowedRoles = [:], Map<String, String> bannedRoles = [:],
                                List<String> caseDefaultHeaders = [], List<String> taskDefaultHeaders = [],
                                Double order = null) {
        MenuItemBody body = new MenuItemBody(uri, identifier, name, icon)
        body.setAllowedRoles(collectRolesForPreferenceItem(allowedRoles))
        body.setBannedRoles(collectRolesForPreferenceItem(bannedRoles))
        body.setUseTabbedView(true)
        body.setOrder(order)
        if (filter == null) {
            body.setView(createLegacyMenuItemViews(new FilterBody(null), caseDefaultHeaders, taskDefaultHeaders))
        } else {
            body.setView(createLegacyMenuItemViews(filter, caseDefaultHeaders, taskDefaultHeaders))
        }

        return createOrUpdateMenuItem(body)
    }

    /**
     * Creates or updates menu item with given identifier along with the filter instance. It's safe to use on existing
     * menu item instance, that doesn't contain filter. In such case, missing filter will be created with provided
     * parameters.
     *
     * @param uri resource where the item is located in
     * @param itemIdentifier unique identifier of item
     * @param itemAndFilterName displayed label in menu and tab
     * @param filterQuery elastic query for filter
     * @param filterType type of filter. Possible values: {@value DefaultFiltersRunner#FILTER_TYPE_CASE} or
     * {@value DefaultFiltersRunner#FILTER_TYPE_TASK}
     * @param filterVisibility possible values: {@value DefaultFiltersRunner#FILTER_VISIBILITY_PRIVATE} or
     * {@value DefaultFiltersRunner#FILTER_VISIBILITY_PUBLIC}
     * @param filterAllowedNets List of allowed nets. Element of list is process identifier
     * @param itemAndFilterIcon displayed icon in menu and tab
     * @param itemAllowedRoles Map of roles, which have access to the item. Key is role_id in XML and value is process
     * identifier where the role exists
     * @param itemBannedRoles Map of roles, which don't have access to the item. Key is role_id in XML and value is process
     * identifier where the role exists
     * @param itemCaseDefaultHeaders List of headers displayed in case view
     * @param itemTaskDefaultHeaders List of headers displayed in task view
     * @param filterMetadata metadata for filter. If no value is provided, then default value is used: {@link #defaultFilterMetadata(String)}
     * @param order optional ascending menu order; items without a value are displayed after ordered items
     *
     * @return created or updated menu item instance along with the actual filter
     * */
    @Deprecated(since = "6.5.0")
    Case createOrUpdateMenuItemAndFilter(String uri, String itemIdentifier, def itemAndFilterName, String filterQuery,
                                         String filterType, String filterVisibility, List<String> filterAllowedNets = [],
                                         String itemAndFilterIcon = "filter_none", Map<String, String> itemAllowedRoles = [:],
                                         Map<String, String> itemBannedRoles = [:], List<String> itemCaseDefaultHeaders = [],
                                         List<String> itemTaskDefaultHeaders = [], def filterMetadata = null,
                                         Double order = null) {
        MenuItemBody body = new MenuItemBody(uri, itemIdentifier, itemAndFilterName, itemAndFilterIcon)
        body.allowedRoles = collectRolesForPreferenceItem(itemAllowedRoles)
        body.bannedRoles = collectRolesForPreferenceItem(itemBannedRoles)
        body.setUseTabbedView(true)
        body.setOrder(order)

        FilterBody filterBody = new FilterBody()
        filterBody.setTitle((itemAndFilterName instanceof I18nString) ? itemAndFilterName : new I18nString(itemAndFilterName as String))
        filterBody.setQuery(filterQuery)
        filterBody.setType(filterType)
        filterBody.setAllowedNets(filterAllowedNets)
        filterBody.setIcon(itemAndFilterIcon)
        filterBody.setVisibility(filterVisibility)
        filterBody.setMetadata(filterMetadata as Map<String, Object>)
        body.setView(createLegacyMenuItemViews(filterBody, itemCaseDefaultHeaders, itemTaskDefaultHeaders))

        return menuItemService.createOrUpdateMenuItem(body)
    }

    /**
     * Creates or updates menu item with given identifier.
     *
     * @param body data for menu item
     *
     * @return created or updated menu item instance
     * */
    Case createOrUpdateMenuItem(MenuItemBody body) {
        return menuItemService.createOrUpdateMenuItem(body)
    }

    /**
     * Creates or updates menu item with given identifier along with the filter instance. It's safe to use on existing
     * menu item instance, that doesn't contain filter. In such case, missing filter will be created with provided
     * parameters.
     *
     * @param body data for menu item
     * @param filterQuery elastic query for filter
     * @param filterType type of filter. Possible values: {@value DefaultFiltersRunner#FILTER_TYPE_CASE} or
     * {@value DefaultFiltersRunner#FILTER_TYPE_TASK}
     * @param filterVisibility possible values: {@value DefaultFiltersRunner#FILTER_VISIBILITY_PRIVATE} or
     * {@value DefaultFiltersRunner#FILTER_VISIBILITY_PUBLIC}
     * @param filterAllowedNets List of allowed nets. Element of list is process identifier
     * @param filterMetadata metadata for filter. If no value is provided, then default value is used: {@link #defaultFilterMetadata(String)}
     *
     * @return created or updated menu item instance along with the actual filter
     * */
    @Deprecated(since = "6.5.0")
    Case createOrUpdateMenuItemAndFilter(MenuItemBody body, String filterQuery, String filterType, String filterVisibility,
                                         List<String> filterAllowedNets = [], def filterMetadata = null) {
        body.setUseTabbedView(true)

        FilterBody filterBody = new FilterBody()
        filterBody.setTitle(body.getMenuName())
        filterBody.setQuery(filterQuery)
        filterBody.setType(filterType)
        filterBody.setAllowedNets(filterAllowedNets)
        filterBody.setIcon(body.getMenuIcon())
        filterBody.setVisibility(filterVisibility)
        filterBody.setMetadata(filterMetadata as Map<String, Object>)
        body.setView(createLegacyMenuItemViews(filterBody))

        return menuItemService.createOrUpdateMenuItem(body)
    }

    /**
     * Creates menu item or ignores it if already exists
     *
     * @param body configuration class for menu item
     *
     * @return created or existing menu item instance
     * */
    Case createOrIgnoreMenuItem(MenuItemBody body) {
        return menuItemService.createOrIgnoreMenuItem(body)
    }

    /**
     * Creates menu item or ignores it if already exists. If existing item does not contain filter, the filter instance
     * is created by provided parameters.
     *
     * @param body configuration class for menu item
     *
     * @return created or existing menu item instance
     * */
    @Deprecated(since = "6.5.0")
    Case createOrIgnoreMenuItemAndFilter(MenuItemBody body, String filterQuery, String filterType, String filterVisibility,
                                         List<String> filterAllowedNets = [], def filterMetadata = null) {
        body.setUseTabbedView(true)

        FilterBody filterBody = new FilterBody()
        filterBody.setTitle(body.getMenuName())
        filterBody.setQuery(filterQuery)
        filterBody.setType(filterType)
        filterBody.setAllowedNets(filterAllowedNets)
        filterBody.setIcon(body.getMenuIcon())
        filterBody.setVisibility(filterVisibility)
        filterBody.setMetadata(filterMetadata as Map<String, Object>)

        body.setView(createLegacyMenuItemViews(filterBody))

        return menuItemService.createOrIgnoreMenuItem(body)
    }

    /**
     * Updates existing menu item with provided values.
     *
     * @param item Menu item instance to be updated
     * @param body data to update in menu item instance
     *
     * @return updated menu item instance
     * */
    Case updateMenuItem(Case item, MenuItemBody body) {
        return menuItemService.updateMenuItem(item, body)
    }

    static Map defaultFilterMetadata(String type) {
        return FilterBody.getDefaultMetadata(type)
    }

    void removeChildItemFromParent(String folderId, Case childItem) {
        menuItemService.removeChildItemFromParent(folderId, childItem)
    }

    String makeUrl(String publicViewUrl, String identifier) {
        return "${publicViewUrl}/${Base64.getEncoder().encodeToString(identifier.bytes)}" as String
    }

    String makeUrl(String identifier) {
        return makeUrl(securityProperties.web.publicWeb.url, identifier)
    }

    void updateMultichoiceWithCurrentNode(MultichoiceMapField field, String path) {
        String currentPath = path ?: MenuItemConstants.PATH_SEPARATOR
        List<String> splitPathList = splitUriPath(currentPath)

        change field options { findOptionsBasedOnSelectedNode(currentPath, splitPathList) }
        change field value { splitPathList }
    }

    List<String> splitUriPath(String path) {
        String rootPath = MenuItemConstants.PATH_SEPARATOR
        if (path == null || path.isEmpty()) {
            return [rootPath]
        }
        String[] splitPath = path.split(MenuItemConstants.PATH_SEPARATOR)
        if (splitPath.length == 0 && path == rootPath) {
            splitPath = [rootPath]
        } else if (splitPath.length == 0) {
            throw new IllegalArgumentException("Wrong path value: \"${path}\"")
        } else {
            splitPath[0] = rootPath
        }
        return splitPath as ArrayList
    }

    Map<String, I18nString> findOptionsBasedOnSelectedNode(String path) {
        return findOptionsBasedOnSelectedNode(path, splitUriPath(path))
    }

    Map<String, I18nString> findOptionsBasedOnSelectedNode(String path, List<String> splitPathList) {
        Map<String, I18nString> options = new LinkedHashMap<>()

        options.putAll(splitPathList.collectEntries { [(it): new I18nString(it)] })

        Case caseByPath = findFolderCase(path)
        Collection<String> childrenIds = caseByPath?.dataSet?.get(MenuItemConstants.FIELD_CHILD_ITEM_IDS)?.value as Collection<String>
        for (String id : childrenIds ?: []) {
            Case childCase = workflowService.findOne(id)
            String childIdentifier = childCase?.dataSet?.get(MenuItemConstants.FIELD_IDENTIFIER)?.value as String
            if (childIdentifier != null && !childIdentifier.isEmpty()) {
                options.put(childIdentifier, new I18nString(childIdentifier))
            }
        }

        return options
    }

    String getCorrectedUri(String uncheckedPath) {
        String rootPath = MenuItemConstants.PATH_SEPARATOR
        if (uncheckedPath == null || uncheckedPath.isEmpty()) {
            return rootPath
        }

        String correctedPath = uncheckedPath.startsWith(rootPath) ? uncheckedPath : rootPath + uncheckedPath
        while (correctedPath != rootPath && findFolderCase(correctedPath) == null) {
            correctedPath = parentPath(correctedPath)
        }
        return correctedPath
    }

    Field<?> getFieldOfTask(String taskId, String fieldId) {
        Task task = taskService.findOne(taskId)
        Case taskCase = workflowService.findOne(task.caseId)
        return taskCase.getPetriNet().getDataSet().get(fieldId)
    }

    String resolveStoragePath(Case aCase, String fileFieldId, String fileName) {
        Optional<Field<?>> storageFieldOptional = aCase.getPetriNet().getField(fileFieldId)
        if (storageFieldOptional.isEmpty()) {
            throw new IllegalArgumentException("Field with id [%s] does not exist on Petri Net [%s]".formatted(fileFieldId, aCase.getPetriNetId()))
        }
        Field<?> field = storageFieldOptional.get()
        if (!(field instanceof StorageField)) {
            throw new IllegalArgumentException("Field with id [%s] is not a StorageField on Petri Net [%s]".formatted(fileFieldId, aCase.getPetriNetId()))
        }
        StorageField<?> storageField = (StorageField<?>) field
        IStorageService storageService = storageResolverService.resolve(storageField.storageType)
        return storageService.getPath(aCase.stringId, fileFieldId, fileName)
    }

    Group findGroupByIdentifier(String identifier) {
        return groupService.findByIdentifier(identifier).orElse(null)
    }

    Group findGroupById(String groupId) {
        return groupService.findById(groupId)
    }

    Page<Group> findGroups(Closure<Predicate> predicate = {it.identifier.isNotNull()}, Pageable pageable = Pageable.unpaged()) {
        QGroup qGroup = new QGroup("group")
        return groupService.findByPredicate(predicate(qGroup), pageable)
    }

    Group createGroup(String identifier, String title = "", AbstractUser owner = userService.getLoggedOrSystem()) {
        return groupService.create(identifier, title, owner)
    }

    void deleteGroup(Group group) {
        groupService.delete(group)
    }

    Group saveGroup(Group group) {
        return groupService.save(group)
    }

    Group addUserToGroup(String groupId, String userId, String realmId) {
        return groupService.addUser(groupId, userId, realmId)
    }

    Group removeUserFromGroup(String groupId, String userId, String realmId) {
        return groupService.removeUser(groupId, userId, realmId)
    }

    Group addAuthorityToGroup(String groupId, String authorityId) {
        return groupService.addAuthority(groupId, authorityId)
    }

    Group removeAuthorityFromGroup(String groupId, String authorityId) {
        return groupService.removeAuthority(groupId, authorityId)
    }

    Group addRoleToGroup(String groupId, String roleId) {
        return groupService.addRole(groupId, roleId)
    }

    Group removeRoleFromGroup(String groupId, String roleId) {
        return groupService.removeRole(groupId, roleId)
    }

    Pair<Group, Group> addSubGroup(String groupId, String subGroupId) {
        return groupService.addSubgroup(groupId, subGroupId)
    }

    Pair<Group, Group> removeSubGroup(String groupId, String subGroupId) {
        return groupService.removeSubgroup(groupId, subGroupId)
    }

    /**
     * Returns page of all authorities.
     *
     * @param pageable page configuration, by default the whole first backend page is returned
     * @return page of {@link Authority} objects
     */
    Page<Authority> findAllAuthorities(Pageable pageable = PageRequest.of(0, paginationProperties.getBackendPageSize())) {
        return authorityService.findAll(pageable)
    }

    /**
     * Returns authority of given name. If the authority does not exist, it is created.
     *
     * @param name name of the authority
     * @return existing or newly created {@link Authority}
     */
    Authority getOrCreateAuthority(String name) {
        return authorityService.getOrCreate(name)
    }

    /**
     * Returns authority by its database id.
     *
     * @param id id of the authority
     * @return found {@link Authority}
     */
    Authority getAuthority(String id) {
        return authorityService.getOne(id)
    }

    /**
     * Returns authority of given name. Throws an exception if such authority does not exist.
     *
     * @param name name of the authority
     * @return found {@link Authority}
     */
    Authority getAuthorityByName(String name) {
        return authorityService.findByName(name)
    }

    /**
     * Returns authority of given name or null if such authority does not exist.
     *
     * @param name name of the authority
     * @return found {@link Authority} or null
     */
    Authority findAuthorityByName(String name) {
        Optional<Authority> authority = authorityService.findOptionalByName(name)
        if (authority.isEmpty()) {
            log.warn("Cannot find authority with name [" + name + "]")
            return null
        }
        return authority.get()
    }

    /**
     * Returns authorities of given ids.
     *
     * @param ids ids of the authorities
     * @param pageable page configuration, by default the whole first backend page is returned
     * @return list of found {@link Authority} objects
     */
    List<Authority> findAuthoritiesByIds(Collection<String> ids, Pageable pageable = PageRequest.of(0, paginationProperties.getBackendPageSize())) {
        if (ids == null || ids.isEmpty()) {
            return []
        }
        return authorityService.findAllByIds(ids, pageable).content
    }

    /**
     * Returns authorities of given scope. Scope contains authorities of the same name prefix, f.e. <code>"PROCESS*"</code>
     * returns authorities PROCESS_UPLOAD, PROCESS_DELETE etc. Scope <code>"*"</code> returns every authority.
     *
     * @param scope scope of the authorities
     * @return list of found {@link Authority} objects
     */
    List<Authority> findAuthoritiesByScope(String scope) {
        return authorityService.findByScope(scope)
    }

    /**
     * Searches authorities by full text query on the authority name.
     *
     * @param fullText text to be searched for, null or empty text returns all authorities
     * @param pageable page configuration, by default the whole first backend page is returned
     * @return list of found {@link Authority} objects
     */
    List<Authority> searchAuthorities(String fullText, Pageable pageable = PageRequest.of(0, paginationProperties.getBackendPageSize())) {
        AuthoritySearchDto searchDto = new AuthoritySearchDto()
        searchDto.setFullText(fullText)
        return authorityService.search(searchDto, pageable).content
    }

    /**
     * Deletes authority of given name. Nothing happens if such authority does not exist.
     *
     * @param name name of the authority
     */
    void deleteAuthority(String name) {
        authorityService.delete(name)
    }

    /**
     * @return set of default authorities of a user
     */
    Set<Authority> defaultUserAuthorities() {
        return authorityService.getDefaultUserAuthorities()
    }

    /**
     * @return set of default authorities of an anonymous user
     */
    Set<Authority> defaultAnonymousAuthorities() {
        return authorityService.getDefaultAnonymousAuthorities()
    }

    /**
     * @return set of default authorities of an admin
     */
    Set<Authority> defaultAdminAuthorities() {
        return authorityService.getDefaultAdminAuthorities()
    }
}
