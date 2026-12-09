import { Button, Card, CardActions, CardContent, CardMedia, Grid } from '@mui/material';
import $t from '@t';
import React, { useCallback } from 'react';
import { useNavigate } from 'react-router-dom';
import { withStyles } from 'tss-react/mui';
import AppBarContainer from '../../../../common/components/layout/AppBarContainer';
import IntegrationDescription from './components/IntegrationDescription';
import IntegrationTypes from './IntegrationTypes';

const styles = theme => ({
  image: {
    maxWidth: "200px",
    minWidth: 0,
    padding: theme.spacing(1, 0, 1, 2),
    backgroundSize: "contain",
    "object-fit": "contain"
  }
});

const Integrations = React.memo<any>(({
   classes
  }) => {
  const navigate = useNavigate();

  const handleClick = useCallback(
    type => {
      navigate(`/automation/integration/${type}/new`);
    },
    [navigate]
  );

  return (
    <AppBarContainer
      disableInteraction
      hideSubmitButton
      hideHelpMenu
      noDrawer
      title={$t('integrations')}
    >
      <Grid container spacing={5}>
        {Object.keys(IntegrationTypes).map(key => (
          <Grid size={{ xs: 12, lg: 6 }} key={key}>
            <Card className="flex-row h-100">
              <CardMedia
                component="img"
                className={classes.image}
                image={IntegrationTypes[key].image}
                alt={IntegrationTypes[key].name}
              />
              <div className="flex-column justify-content-end flex-fill">
                <CardContent className="flex-fill">
                  <IntegrationDescription item={IntegrationTypes[key]} />
                </CardContent>
                <CardActions className="justify-content-end">
                  <Button
                    onClick={() => handleClick(key)}
                    variant="contained"
                    size="small"
                    color="primary"
                    className="integrationsButton"
                  >
                    {$t('add')}
                  </Button>
                </CardActions>
              </div>
            </Card>
          </Grid>
        ))}
      </Grid>
    </AppBarContainer>
  );
});

export default withStyles(Integrations, styles);
