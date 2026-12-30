import React from 'react'
import ReactDOM from 'react-dom/client'

import { Provider } from 'react-redux'
import { store } from './store/store'

import App from './App'
import { AuthProvider } from 'react-oauth2-code-pkce'
import { authConfig } from './authConfig'
import './index.css'
import './App.css'

const root = ReactDOM.createRoot(document.getElementById('root'))
root.render(
  <AuthProvider
    authConfig={authConfig}
    loadingComponent={
      <div className="loading-screen">
        <div className="spinner-lg" />
        <span>Connecting to AeroFit...</span>
      </div>
    }
  >
    <Provider store={store}>
      <App />
    </Provider>
  </AuthProvider>,
)
