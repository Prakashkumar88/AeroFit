import { createSlice } from '@reduxjs/toolkit';

const authSlice = createSlice({
  name: 'auth',
  initialState: {
    user: null,
    token: null,
    userId: null,
    sessionExpired: false,
  },
  reducers: {
    setCredentials: (state, action) => {
      state.user = action.payload.user || null;
      state.token = action.payload.token || null;
      state.userId = action.payload.user?.sub || null;
      state.sessionExpired = false;
    },
    logout: (state) => {
      state.user = null;
      state.token = null;
      state.userId = null;
      state.sessionExpired = false;
    },
    expireSession: (state) => {
      state.user = null;
      state.token = null;
      state.userId = null;
      state.sessionExpired = true;
    },
  },
});

export const { setCredentials, logout, expireSession } = authSlice.actions;
export default authSlice.reducer;
