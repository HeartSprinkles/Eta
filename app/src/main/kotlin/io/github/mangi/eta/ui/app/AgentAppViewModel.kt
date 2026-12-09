package io.github.mangi.eta.ui.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.mangi.eta.ui.state.AgentConversationHost
import io.github.mangi.eta.ui.state.AgentMemoryStore
import io.github.mangi.eta.ui.state.AgentSkillsStore
import io.github.mangi.eta.ui.state.PermissionHealthStore

/** Activity 级 UI 存储；会话状态在前台和后台续跑之间共享。 */
internal class AgentAppViewModel(application: Application) : AndroidViewModel(application) {
    val state = AgentConversationHost.state(application)
    val skills = AgentSkillsStore(application, viewModelScope)
    val memory = AgentMemoryStore(application, viewModelScope)
    val permissionHealth = PermissionHealthStore(application, viewModelScope)
    private val terminalHost = TerminalSessionHost.get(application)
    val terminalStore = terminalHost.terminal
    val consoleStore = terminalHost.console
}
