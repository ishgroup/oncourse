import React from "react";
import { connect } from "react-redux";
import { Dispatch } from "redux";
import { withRouter } from "../../../../common/utils/withRouter";
import * as SecuritySettingsModel from "../../../../model/preferences/security/SecuritySettings";
import { State } from "../../../../reducers/state";
import { CLEAR_USER_PASSWORD } from "../../actions";
import { getAdministrationSites } from "../../../entities/sites/actions";
import UsersForm from "./components/UsersForm";

class Users extends React.Component<any, any> {
  componentDidMount() {
    this.props.onInit();
  }

  componentDidUpdate(prevProps) {
    if (prevProps.location !== this.props.location) {
      this.onHistoryChange();
    }
  }

  componentWillUnmount() {
    this.onHistoryChange();
  }

  shouldComponentUpdate({
    params: { id },
    location,
    users,
    submitSucceeded,
    formEmail,
  }) {
    const currentName = this.props.params.id;

    if (currentName === "new" && submitSucceeded) {
      const newUser = users.find(item => item.email === formEmail);

      if (newUser && newUser.id) {
        setTimeout(() => {
          this.props.navigate("/security/users/" + newUser.id);
        });
      }
    }

    return (
      !this.props.users || !this.props.sites || currentName !== id || currentName === "new" || Boolean(submitSucceeded)
      || this.props.location !== location
    );
  }

  onHistoryChange = () => {
    const { newPassword, clearPassword } = this.props;

    if (newPassword) {
      clearPassword();
    }
  };

  validateUniqueNames = (val, all, props) => {
    const { users } = this.props;

    const matches = users.filter(i => i.email === val.trim() && props.user.id !== i.id);

    return matches.length > 0 ? "User email must be unique" : undefined;
  };

  render() {
    const {
      params: { id },
      users,
      userRoles,
      sites,
      passwordComplexityFlag
    } = this.props;

    const isNew = id === "new";

    const currentUser = isNew
      ? {
          administrationCentre: null,
          admin: false,
          active: true,
          accessEditor: false,
          passwordUpdateRequired: false
        }
      : users && users.find(item => item.id.toString() === id);

    const oldEmail = isNew ? null : currentUser ? currentUser.email : null;

    return sites ? (
      <UsersForm
        user={currentUser}
        userRoles={userRoles}
        sites={sites}
        isNew={isNew}
        passwordComplexityFlag={passwordComplexityFlag}
        oldEmail={oldEmail}
        validateUniqueNames={this.validateUniqueNames}
      />
    ) : null;
  }
}

const mapStateToProps = (state: State) => ({
  users: state.security.users,
  userRoles: state.security.userRoles,
  sites: state.sites.adminSites,
  passwordComplexityFlag:
    state.preferences
    && state.preferences.security
    && state.preferences.security[SecuritySettingsModel.SecurityPasswordComplexity.uniqueKey],
  submitSucceeded: state.form.UsersForm && state.form.UsersForm.submitSucceeded,
  formEmail: state.form.UsersForm && state.form.UsersForm.values && state.form.UsersForm.values.email,
  newPassword: state.security.newPassword
});

const mapDispatchToProps = (dispatch: Dispatch<any>) => ({
  onInit: () => {
    dispatch(getAdministrationSites());
  },
  clearPassword: () => dispatch({ type: CLEAR_USER_PASSWORD })
});

export default connect<any, any, any>(mapStateToProps, mapDispatchToProps)(withRouter(Users));
